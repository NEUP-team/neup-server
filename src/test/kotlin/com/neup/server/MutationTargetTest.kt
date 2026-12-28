package com.neup.server

import jakarta.servlet.Filter
import org.junit.jupiter.api.Test
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider
import org.springframework.core.type.filter.AnnotationTypeFilter
import org.springframework.core.type.filter.AssignableTypeFilter
import org.springframework.stereotype.Component
import org.springframework.web.bind.annotation.RestController
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

// 서비스·필터·설정을 새로 만들면 변이 테스트 대상에 넣거나, 넣지 않는 이유를 여기에 적어야 빌드가 통과합니다.
class MutationTargetTest {

    private val targets = System.getProperty("mutation.targets").split(",")

    @Test
    fun `모든 서비스·필터·설정이 변이 테스트 대상이거나 뺀 이유가 있다`() {
        val classes = findClasses()
        val undecided = classes.filterNot { isTarget(it) || it in EXCLUDED }
        val unnecessary = EXCLUDED.keys.filter { it !in classes || isTarget(it) }

        assertTrue("$PACKAGE.auth.AuthService" in classes)
        assertEquals(emptyList(), undecided, "build.gradle.kts의 mutationTargets나 EXCLUDED에 넣어야 하는 클래스")
        assertEquals(emptyList(), unnecessary, "없어졌거나 이미 대상이라 EXCLUDED에서 지워야 하는 클래스")
    }

    @Test
    fun `변이 테스트 대상은 모두 실제로 있는 코드다`() {
        val missing = targets.filter { target ->
            val path = target.removeSuffix("*").replace('.', '/')
            val directory = File("src/main/kotlin", path.substringBeforeLast("/"))
            directory.listFiles().orEmpty().none { it.name.startsWith(path.substringAfterLast("/")) }
        }

        assertEquals(emptyList(), missing)
    }

    @Test
    fun `대상 코드를 고친 PR에서 변이 테스트가 돈다`() {
        val expectedPaths = targets.map { target ->
            val path = "src/*/kotlin/" + target.removeSuffix("*").replace('.', '/')
            if (path.endsWith("/")) "$path**" else "$path*"
        }
        val workflowPaths = File(".github/workflows/mutation.yml").readLines()
            .map { it.trim().removePrefix("- ") }
            .filter { it.startsWith("src/") }

        assertEquals(expectedPaths.toSet(), workflowPaths.toSet())
    }

    // 컨트롤러는 ApiListTest와 API마다 쓰는 테스트로 확인하므로 뺍니다.
    private fun findClasses(): Set<String> {
        val scanner = ClassPathScanningCandidateComponentProvider(false)
        scanner.addIncludeFilter(AnnotationTypeFilter(Component::class.java))
        scanner.addIncludeFilter(AssignableTypeFilter(Filter::class.java))
        scanner.addExcludeFilter(AnnotationTypeFilter(RestController::class.java))
        return scanner.findCandidateComponents(PACKAGE)
            .filter { "/classes/kotlin/main/" in it.resourceDescription.orEmpty() }
            .mapNotNull { it.beanClassName }
            .toSet()
    }

    private fun isTarget(className: String): Boolean = targets.any { className.startsWith(it.removeSuffix("*")) }

    companion object {
        private const val PACKAGE = "com.neup.server"
        private const val ERROR_REPORT_REASON = "변이 테스트가 시간 초과로만 끝나 결과를 믿을 수 없음. 개인정보 거르기는 ErrorReportTest로 확인"
        private val EXCLUDED = mapOf(
            "$PACKAGE.NeupServerApplication" to "서버를 켜기만 함",
            "$PACKAGE.bookmark.BookmarkService" to "내 담아 두기만 바꾸고, 틀려도 다시 담거나 뺄 수 있음",
            "$PACKAGE.common.ClockConfig" to "시계를 만들기만 함",
            "$PACKAGE.common.ErrorResponseWriter" to "정해 둔 오류 코드와 문구만 씀",
            "$PACKAGE.common.GlobalExceptionHandler" to "예외를 정해 둔 오류 코드로 바꾸기만 함",
            "$PACKAGE.common.errorreport.ErrorReportConfig" to ERROR_REPORT_REASON,
            "$PACKAGE.common.errorreport.ErrorReportLimiter" to ERROR_REPORT_REASON,
            "$PACKAGE.common.errorreport.ErrorReportStarter" to ERROR_REPORT_REASON,
            "$PACKAGE.post.PostResponseAssembler" to "이미 고른 글을 응답 모양으로 바꾸기만 함",
            "$PACKAGE.thanks.ThanksService" to "내 덕분에 빠졌어요만 바꾸고, 틀려도 다시 보내거나 취소할 수 있음",
            "$PACKAGE.user.RandomNicknameGenerator" to "임의 닉네임을 만들기만 함"
        )
    }
}
