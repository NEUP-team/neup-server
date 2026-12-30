package com.neup.server.moderation

import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

// 막은 뒤 예외를 던져도 기록과 센 양이 남고, Google을 기다리는 동안 DB 연결을 잡고 있지 않게 하나씩 짧게 저장합니다.
@Service
class ContentCheckStore(
    private val contentCheckRepository: ContentCheckRepository,
    private val repeatedBlockRepository: RepeatedBlockRepository,
    private val properties: ContentCheckProperties,
    private val clock: Clock
) {

    @Transactional(timeout = TIMEOUT_SECONDS)
    fun tryUseUserUnits(userId: Long, units: Int): Boolean =
        contentCheckRepository.addUserUnits(userId, today(), units, properties.maxUnitsPerUserPerDay) > 0

    @Transactional(timeout = TIMEOUT_SECONDS)
    fun tryUseGoogleUnits(units: Int): Boolean =
        contentCheckRepository.addGoogleUnits(today(), units, properties.google.maxUnitsPerDay) > 0

    // 한 사람이 서버 전체의 한도를 다 써 버리지 못하게 사람별 한도를 먼저 봅니다.
    @Transactional(timeout = TIMEOUT_SECONDS)
    fun tryUseAiCheck(userId: Long): Boolean {
        val limits = properties.ai
        return contentCheckRepository.addUserAiCheck(userId, today(), limits.maxChecksPerUserPerDay) > 0 &&
            contentCheckRepository.addAiCheck(today(), limits.maxChecksPerDay) > 0
    }

    @Transactional(timeout = TIMEOUT_SECONDS)
    fun tryUseUserLinks(userId: Long, links: Int): Boolean =
        contentCheckRepository.addUserLinks(userId, today(), links, properties.link.maxLinksPerUserPerDay) > 0

    @Transactional(timeout = TIMEOUT_SECONDS)
    fun tryUseLinks(links: Int): Boolean =
        contentCheckRepository.addLinks(today(), links, properties.link.maxLinksPerDay) > 0

    @Transactional(timeout = TIMEOUT_SECONDS)
    fun saveBlocked(userId: Long, target: CheckTarget, reasons: List<String>, content: String) {
        val now = clock.instant()
        // 닉네임은 검사가 거칠어 멀쩡한 이름도 막힐 수 있으므로 남기기만 하고 정지에는 세지 않습니다.
        val isCounted = target != CheckTarget.NICKNAME
        if (isCounted) repeatedBlockRepository.addBlock(userId, now)
        contentCheckRepository.insertBlocked(userId, target.name, toColumn(reasons), content, now)
        if (isCounted) restrictIfRepeated(userId, now)
    }

    private fun restrictIfRepeated(userId: Long, now: Instant) {
        val limits = properties.repeatedBlock
        repeatedBlockRepository.suspendWritingIfRepeated(
            userId = userId,
            countedAfter = now.minus(limits.countWindow),
            threshold = limits.suspendThreshold,
            now = now,
            suspendedUntil = now.plus(limits.writeSuspension)
        )
        repeatedBlockRepository.flagUserIfRepeated(userId, limits.reviewThreshold, now)
    }

    // 글이나 댓글을 저장하는 트랜잭션에 함께 넣어, 확인 목록에 빠진 채 올라가는 일이 없게 합니다.
    @Transactional
    fun saveFlag(target: CheckTarget, postId: Long, commentId: Long?, flag: ContentFlag) {
        contentCheckRepository.flag(
            targetType = target.name,
            postId = postId,
            commentId = commentId,
            isFullyChecked = flag.isFullyChecked,
            reasons = toColumn(flag.reasons),
            contentSnapshot = flag.content,
            createdAt = clock.instant()
        )
    }

    @Transactional(timeout = TIMEOUT_SECONDS)
    fun deleteExpired() {
        contentCheckRepository.deleteBlockedBefore(clock.instant().minus(properties.blockedContentRetention))
        contentCheckRepository.deleteUserUsagesBefore(today())
        contentCheckRepository.deleteUserAiChecksBefore(today())
        contentCheckRepository.deleteUserLinksBefore(today())
    }

    private fun toColumn(reasons: List<String>): String = reasons.joinToString(", ").take(MAX_REASONS_LENGTH)

    private fun today(): LocalDate = LocalDate.ofInstant(clock.instant(), KOREA)

    companion object {
        private const val TIMEOUT_SECONDS = 3
        private const val MAX_REASONS_LENGTH = 500
        private val KOREA = ZoneId.of("Asia/Seoul")
    }
}
