# CLAUDE.md

늪(Neup) 서버 저장소에서 Claude Code가 따르는 규칙입니다. 화면 저장소(Neup)의 규칙과 승인 흐름은 여기에 적용하지 않습니다.

## 프로젝트 개요

- 나의 최애를 소개하고 다음에 빠질 것을 찾는 커뮤니티 "늪"의 API 서버입니다. 기획·입력 제한은 노션 "늪 프로젝트 시작 문서", API 형태는 노션 "API 명세"를 따릅니다.
- API를 만들거나 바꾸기 전에 "API 명세"를 조회하고, 형태가 바뀌면 명세를 먼저 고칩니다.
- 문구에 "사랑"을 쓰지 않고 "최애"와 "빠지다"를 씁니다.
- 코드 이름은 화면과 같습니다: 소개 글 `post`, 대상 `subject`, 종류 `category`, 빠진 이유 `reason`, 입문 자료 `guide`, 다음 한 걸음 `nextStep`, 빠지는 포인트 `hook`, 덕분에 빠졌어요 `thanks`, 댓글 `comment`, 담아 두기 `bookmark`, 소개한 사람 `author`, 새 소식 `reaction`

## 보안·안정성 (최우선)

- 우선순위는 ① 보안·안정성 ② 기능·속도·편의 ③ 비용입니다. 보안과 안정성이 확실하지 않으면 기능을 줄이거나 미루고, 나쁜 사용자가 있다고 보고 만듭니다. 비용을 아끼려고 보안과 안정성을 낮추지 않습니다.
- 모든 입력은 서버에서 다시 검사합니다. 글자 수·개수·형식은 요청 DTO의 Bean Validation으로, 요청 본문·목록 `size`·파라미터에는 상한을 둡니다.
- API마다 반복 요청 제한을 둡니다. 같은 사용자(비로그인은 IP)가 짧은 시간에 많이 보내면 `429 TOO_MANY_REQUESTS`로 막고, 로그인·쓰기·댓글·덕분에 빠졌어요는 더 엄격하게 둡니다.
- API마다 인증과 권한(내 것만 고치고 지우기)을 서버에서 확인합니다. 화면이 버튼을 숨긴 것을 권한으로 보지 않습니다.
- 외부 호출(카카오·구글 등)에는 타임아웃을 둡니다. 한 요청이 DB·메모리를 끝없이 쓰지 않게 조회 개수에 상한을 둡니다.
- 오류 응답에 내부 정보(예외 메시지, 스택, SQL, 다른 사용자 존재 여부)를 담지 않습니다. 토큰·쿠키는 HttpOnly·서명·만료를 갖추고, 비밀 값은 원문 대신 해시로 저장합니다.
- 테스트는 성공뿐 아니라 실패 경우(검증 위반, 권한 없음, 제한 초과, 위조·만료 토큰)를 확인합니다.
- PR 본문 "보안·안정성"에 이번 변경이 막은 공격과 장애, 남은 위험을 적습니다.

## 비용 (보안·안정성, 기능·속도·편의 다음)

- 안전하고 기능·속도·편의도 비슷한 방법이 여럿이면 비용이 적은 쪽을 고릅니다.
- 서버 실행 시간, DB 조회·저장, 로그, 외부 호출이 늘어나는 변경은 구현 전에 얼마나 늘지 확인합니다.
- 사용자가 반복해서 비용을 키울 수 있는 곳에는 횟수나 크기의 상한을 둡니다.
- 보안이나 안정성을 지키는 데 새 비용이 필요하면 스스로 낮추지 않고, 금액과 이유를 알리고 묻습니다.
- PR 본문 "비용"에 늘어나는 비용을 적습니다. 없으면 "없음"이라고 적습니다.

## 기술 스택

- Kotlin, Spring Boot 4.x(뼈대를 만들 때 최신 안정 버전), Java 21, Gradle Kotlin DSL. 버전은 `gradle/libs.versions.toml`에서 관리합니다.
- Spring MVC(동기)로 씁니다. WebFlux·코루틴 컨트롤러는 쓰지 않습니다.
- DB: PostgreSQL + Spring Data JPA, 스키마 변경은 Flyway 마이그레이션 파일로만 합니다. 테스트는 Testcontainers의 PostgreSQL로 돌립니다.
- 배포: Google Cloud Run 서울(`asia-northeast3`). 운영 DB: Supabase Postgres 서울(Session pooler로 접속, Supabase의 Data API·Auth는 쓰지 않음).
- 로그인: 카카오·구글 소셜 로그인. 키는 사용자가 콘솔에서 발급하고, Claude는 값을 받거나 저장소에 적지 않습니다.
- 로컬 실행 포트는 8081입니다(화면 로컬 실행 8080과 겹치지 않게).

## 구조

- 패키지 `com.neup.server` 아래 기능별로 나눕니다: `post/`, `comment/`, `thanks/`, `bookmark/`, `user/`, `auth/`, 공통은 `common/`.
- 기능 패키지 안은 `XxxController` → `XxxService` → `XxxRepository`, 엔티티 `Xxx`, 요청·응답 DTO `XxxRequest`·`XxxResponse`.
- 컨트롤러는 엔티티를 그대로 돌려주지 않고 응답 DTO로 바꿉니다. 트랜잭션(`@Transactional`)은 서비스에만 둡니다.

## API 공통 형태 (뼈대를 만들 때 "API 명세" 공통 규칙에 옮겨 적음)

- 주소: `/api/v1/<복수형 리소스>` (예: `GET /api/v1/posts`, `POST /api/v1/posts/{postId}/thanks`). JSON 필드는 camelCase, 시각은 ISO-8601 UTC 문자열.
- 목록은 커서 방식 `?cursor=&size=`, 응답 `{ items, nextCursor }`.
- 오류 응답은 한 형태: `{ code, message }`. `code`는 `POST_NOT_FOUND`처럼 대문자 스네이크. 처리는 `common/`의 `@RestControllerAdvice` 한 곳에서 합니다.
- 입력 제한(글자 수·개수)은 요청 DTO의 Bean Validation으로 검사합니다.
- 반복 요청 제한에 걸리면 `429 TOO_MANY_REQUESTS`로 응답합니다.

## 코드 규칙

- `var`보다 `val`, null 처리는 `?:`로 명시적으로. `!!` 금지.
- `let`/`run`/`apply`/`also` 중첩 남용 금지.
- 로깅은 SLF4J로 장애 원인 파악에 필요한 곳(외부 API 실패, 처리하지 못한 예외)에만. `println`·`printStackTrace()` 금지. 토큰·개인정보는 남기지 않습니다.
- trailing comma를 쓰지 않습니다. 주석은 "왜"가 꼭 필요한 곳에만 한국어 `//`로 달고 KDoc은 달지 않습니다. 죽은 코드는 지웁니다.
- 서버 주소·DB 접속 정보·키·배포 주소는 저장소(코드·설정·README·커밋 메시지)에 적지 않습니다. 환경 변수로 받고, 로컬 값은 gitignore된 `application-local.yml`에 두고, 필요한 키 이름은 `application-local.yml.example`에 적습니다. 운영 값은 GCP Secret Manager에 둡니다.

## 테스트

- API마다 테스트를 씁니다: 컨트롤러는 `@SpringBootTest` + MockMvc로 성공 1건과 대표 실패(검증 오류, 없는 리소스, 권한)를 확인합니다. 서비스의 분기 로직은 단위 테스트로 따로 확인합니다.
- `./gradlew test`가 통과한 상태로만 PR을 만듭니다. CI(GitHub Actions)는 PR마다 `./gradlew build`를 돌립니다.

## 작업 흐름 (승인 없이 진행)

- 기본 브랜치는 `develop`, 운영 배포 브랜치는 `release`.
- 이슈 등록 → `develop` 기준 `<type>/<이슈번호>-<설명>` 브랜치 → 구현·테스트 → 커밋 → 푸시 → PR → CI 통과 시 `develop`에 머지.
- 이슈 하나는 API 기능 하나(또는 같은 목적의 준비 작업 묶음)입니다.
- 커밋 메시지 `<type>: <요약>`(`feat`/`fix`/`refactor`/`style`/`chore`/`rename`, scope 없음), 본문에 이유 한두 줄. 커밋 하나에 목적 하나.
- PR을 만들기 전에 노션 "백엔드" 페이지의 문서와 할 일을 확인합니다.
  - 이번 변경으로 내용이 달라진 기존 문서와 할 일은 바로 고칩니다. 아직 운영에 배포하지 않은 내용은 "배포 전"이라고 적습니다.
  - 새로 쓸 만한 문서(기능 명세, 운영, 트러블 슈팅, 학습)가 있으면 후보와 이유만 알리고, 승인받은 뒤 씁니다.
  - PR 본문 "문서"에 고친 문서와 새 문서 후보를 적습니다. 없으면 "없음"이라고 적습니다.
- PR 본문: 작업 내용 → 주요 변경 사항 → 보안·안정성 → 비용 → 규칙에 없어 정한 것(이유 포함) → 테스트 → 문서. 관련 이슈는 `Closes #N`.
- 이슈·PR 담당자는 `GwonDongHyeon21`, 라벨은 주된 type 하나(`feat` → `feature`, 나머지는 type 이름과 같음).
- 커밋 작성자는 `GwonDongHyeon21 <173195988+GwonDongHyeon21@users.noreply.github.com>`. 커밋 메시지와 이슈·PR 본문에 Claude 표기(`Co-Authored-By: Claude`, `Generated with Claude Code` 등)를 넣지 않습니다.
- 다음은 자동으로 하지 않고 멈춰서 묻습니다.
  - `release` 머지와 운영 배포
  - 데이터를 지우거나 되돌릴 수 없는 DB 변경(컬럼·테이블 삭제, 데이터 일괄 수정)
  - 화면이 이미 쓰고 있는 API의 형태 변경
  - 비용이 생기는 외부 서비스 추가, 새 키나 토큰이 필요한 설정
- 규칙에 없는 것은 스스로 정하고 PR 본문 "규칙에 없어 정한 것"에 적습니다. 같은 결정이 두 번 나오면 이 파일에 규칙으로 올리자고 PR에서 제안합니다.
