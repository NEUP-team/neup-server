package com.neup.server.common.ratelimit

import org.slf4j.LoggerFactory
import org.springframework.core.NestedRuntimeException
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference

@Component
class RequestBlocker(
    private val requestBlockService: RequestBlockService,
    private val properties: RequestBlockProperties,
    private val rateLimitProperties: RateLimitProperties,
    private val clock: Clock
) {

    private val log = LoggerFactory.getLogger(javaClass)
    private val rejections = ConcurrentHashMap<BlockTarget, Rejections>()
    private val nextRefreshAt = AtomicReference(Instant.EPOCH)

    @Volatile
    private var rules: Map<BlockTarget, Rule> = emptyMap()

    fun secondsUntilUnblocked(target: BlockTarget): Long? {
        refreshIfStale()
        val rule = activeRule(target) ?: return null
        if (rule.action != RequestBlockAction.BLOCK) return null
        val expiresAt = rule.expiresAt ?: return properties.blockDuration.toSeconds()
        return Duration.between(clock.instant(), expiresAt).toSeconds().coerceAtLeast(1)
    }

    fun recordRejection(target: BlockTarget) {
        if (activeRule(target) != null) return
        if (countRejection(target) == properties.rejectionThreshold) block(target)
    }

    private fun activeRule(target: BlockTarget): Rule? {
        val rule = rules[target] ?: return null
        val isActive = rule.expiresAt == null || clock.instant().isBefore(rule.expiresAt)
        return if (isActive) rule else null
    }

    // 막힌 요청마다 DB를 읽으면 공격이 DB로 번지므로, 정한 간격마다 요청 하나만 목록을 다시 읽습니다.
    private fun refreshIfStale() {
        val now = clock.instant()
        val scheduled = nextRefreshAt.get()
        if (now.isBefore(scheduled)) return
        if (!nextRefreshAt.compareAndSet(scheduled, now.plus(properties.refreshInterval))) return
        try {
            rules = requestBlockService.getActiveBlocks().associate { block ->
                val value = if (block.targetType == BlockTargetType.IP) ClientKey.ofStored(block.target) else block.target
                BlockTarget(block.targetType, value) to Rule(block.action, block.expiresAt)
            }
        } catch (e: NestedRuntimeException) {
            log.warn("차단 목록을 읽지 못해 앞서 읽은 목록을 씁니다.", e)
        }
    }

    private fun countRejection(target: BlockTarget): Int {
        val now = clock.instant()
        if (!rejections.containsKey(target) && rejections.size >= rateLimitProperties.maxTrackedClients) {
            rejections.entries.removeIf { !now.isBefore(it.value.windowEndsAt) }
            // 세지 못해도 1분 한도는 그대로 걸리므로, 메모리를 지키기 위해 새 대상을 세지 않습니다.
            if (rejections.size >= rateLimitProperties.maxTrackedClients) return 0
        }
        val updated = rejections.compute(target) { _, current ->
            if (current == null || !now.isBefore(current.windowEndsAt)) {
                Rejections(now.plus(properties.rejectionWindow), 1)
            } else {
                current.copy(count = current.count + 1)
            }
        }
        return updated?.count ?: 0
    }

    private fun block(target: BlockTarget) {
        try {
            if (requestBlockService.block(target)) {
                log.warn("요청이 너무 많은 대상을 차단했습니다. type={}", target.type)
            }
            nextRefreshAt.set(Instant.EPOCH)
            rejections.remove(target)
        } catch (e: NestedRuntimeException) {
            log.error("요청이 너무 많은 대상을 차단하지 못했습니다.", e)
        }
    }

    private data class Rejections(
        val windowEndsAt: Instant,
        val count: Int
    )

    private data class Rule(
        val action: RequestBlockAction,
        val expiresAt: Instant?
    )
}
