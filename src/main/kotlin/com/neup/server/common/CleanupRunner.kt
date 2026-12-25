package com.neup.server.common

import org.slf4j.LoggerFactory
import org.springframework.core.NestedExceptionUtils

object CleanupRunner {

    private val log = LoggerFactory.getLogger(javaClass)

    // 요청이 없는 동안 Cloud Run이 CPU를 거의 멈추면 정리가 시간 제한을 넘깁니다.
    // 실패를 알아챈 때는 요청이 와서 CPU가 돌아온 때라, 다시 멈추기 전에 기다리지 않고 바로 한 번 더 합니다.
    fun runWithRetry(name: String, cleanup: () -> Unit) {
        try {
            cleanup()
        } catch (e: RuntimeException) {
            val cause = NestedExceptionUtils.getMostSpecificCause(e).javaClass.name
            log.warn("{} 정리가 실패해 한 번 더 시도함. cause={}", name, cause)
            cleanup()
        }
    }
}
