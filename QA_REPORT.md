# SmartRAD HR — QA 분석 및 보수 작업 리포트

| 항목 | 내용 |
|---|---|
| 분석 기준 | `hmy-work2` (`603415e` — Fix QA issues: draft sorting, appointment auto-approval, UI fixes) |
| 원본 저장소 | `hmy1304/SmartRAD-System-3team` (포크 `MJB9595/...` 에는 `main` 만 존재하여 upstream 추가 후 fetch) |
| 보수 브랜치 | `qa-fix-20260731` |
| 작성일 | 2026-07-31 |
| 스택 | Spring Boot 4.1.0 / Java 17 / MySQL 8 + Flyway(V1~V34) · Next.js 16.2.10 / React 19 / TypeScript 5 |
| 규모 | Java 182개 · TS/TSX 108개 · Controller 18개 |

---

## 1. 요약

컴파일·빌드는 **처음부터 전부 통과**했다. 즉 이 프로젝트의 문제는 문법 오류가 아니라 **보안 설정, 인가 설계, 상태값 불일치**에 몰려 있다.

가장 심각한 3건:

1. **회사 급여 기준정보(기본급표·수당·공제) API가 인증 없이 완전 공개** — 조회는 물론 수정·삭제까지 가능
2. **권한 그룹 이름이 코드와 DB에서 서로 달라, 인사담당자·수간호사·시스템관리자가 전부 최하위 권한으로 강등**
3. **휴가 신청이 결재 대기함에 절대 표시되지 않음** — 상태 문자열 불일치로 인한 사실상 기능 미동작

---

## 2. 검증 환경 및 결과

| 검증 | 명령 | 수정 전 | 수정 후 |
|---|---|---|---|
| 백엔드 컴파일 | `./gradlew build -x test` | ✅ | ✅ |
| 프론트 타입체크 | `npx tsc --noEmit` | ✅ | ✅ |
| 프론트 프로덕션 빌드 | `npx next build` | ✅ (19 routes) | ✅ (19 routes) |
| ESLint | `npx eslint` | 20 errors / 5 warnings | 20 errors / 5 warnings (**신규 유입 0건**) |

> ESLint 오류는 전부 기존 코드의 `@typescript-eslint/no-explicit-any` 와 `react-hooks/set-state-in-effect` 이며, 이번 수정으로 늘거나 줄지 않았다. `hmy-work2` 시점 파일을 따로 꺼내 린트해 동일 수치임을 확인했다.

### ⚠️ 수행하지 못한 검증

**애플리케이션 실제 기동(런타임) 검증은 하지 못했다.**

- 3306 포트의 MySQL은 도커 컨테이너가 아니라 네이티브 설치본(`/usr/local/mysql`)이며, 이 프로젝트용 `hp_db` 스키마와 `hp_db_user` 계정이 존재하지 않는다.
- 스키마 생성에 root 자격증명이 필요한데, 비밀번호를 대신 입력하지 않는 것이 원칙이라 중단했다.

따라서 아래는 **직접 확인이 필요**하다:

- Spring Security 필터체인이 의도대로 로딩되는지
- 신규 JPA 파생 쿼리(`findByApproverIdAndStatusIn` 등)가 기동 시점에 파싱되는지
- `@Value` 로 주입한 CORS 오리진 리스트 변환이 정상인지

```bash
/usr/local/mysql/bin/mysql -u root -p -e "CREATE DATABASE IF NOT EXISTS hp_db CHARACTER SET utf8mb4; CREATE USER IF NOT EXISTS 'hp_db_user'@'localhost' IDENTIFIED BY '1234'; GRANT ALL ON hp_db.* TO 'hp_db_user'@'localhost';"
```

```bash
cd backend && JWT_SECRET=$(openssl rand -base64 48) ./gradlew bootRun
```

> 파생 쿼리가 참조하는 필드(`ApprovalLine.approver`, `.status`, `BaseEntity.updatedAt`)가 실재함은 정적으로 확인했으나, 기동 검증을 대체하지는 못한다.

---

## 3. 발견된 문제점

### 🔴 P0 — 보안

#### P0-1. 급여 기준정보 API 무인증 전면 공개

`SecurityConfig` 의 `permitAll` 목록에 `/payroll-settings/**` 가 포함되어 있었다.

```java
.requestMatchers("/error", "/auth/login", "/common-codes/**", "/payroll-settings/**").permitAll()
```

해당 컨트롤러에는 다음 14개 엔드포인트가 있다. **전부 토큰 없이 호출 가능했다.**

| 메서드 | 경로 |
|---|---|
| GET | `/summary`, `/base-salaries`, `/allowances`, `/deductions`, `/minimum-wage` |
| PUT | `/base-salaries/{id}`, `/allowances/{id}`, `/deductions/{id}` |
| POST | `/allowances`, `/deductions` |
| DELETE | `/allowances/{id}`, `/deductions/{id}` |
| PATCH | `/allowances/{id}/toggle-active`, `/deductions/{id}/toggle-active` |

즉 외부인이 회사 전체 기본급표를 열람하고, 수당 항목을 신설·삭제할 수 있는 상태였다. 프론트엔드도 이 사실에 맞춰 `Authorization` 헤더를 **아예 보내지 않고 있었다**.

#### P0-2. 공통코드 마스터 무인증 변경 가능

같은 줄의 `/common-codes/**` 로 인해 `@PostMapping`, `@PatchMapping` 이 무방비였다. 직급·발령유형·근무형태 등 전 시스템이 참조하는 마스터 코드를 누구나 추가·수정할 수 있었다.

#### P0-3. 신원을 클라이언트가 지정 (IDOR)

`ApprovalController` 는 "누가 요청했는지"를 JWT가 아니라 **쿼리 파라미터**로 받는다.

```java
@PatchMapping("/{id}/approve")
public ResponseEntity<ApprovalResponse> approveDocument(
        @PathVariable String id,
        @RequestParam Long approverId) {
    // TODO: 추후 Spring Security 적용 시 @RequestParam 대신 @AuthenticationPrincipal 등으로 인증 정보 사용
```

`approverId` 값만 바꾸면 타인 명의로 결재를 승인·반려할 수 있고, `drafterId` 로 남의 기안함을 열람할 수 있다. 코드베이스 전체에서 `@AuthenticationPrincipal` 사용처는 **0건**, `@PreAuthorize` 는 `AttendanceController` 4곳과 `LeaveController` 클래스 레벨 `isAuthenticated()` 뿐이다.

동일 패턴이 `AttendanceController`(`employeeId`), `DutyScheduleController`(`requesterId`), `LeaveController`(`employeeId`) 에도 존재한다.

#### P0-4. CORS 전면 개방 + 자격증명 허용

```java
config.setAllowedOriginPatterns(List.of("*"));
config.setAllowedHeaders(List.of("*"));
config.setAllowCredentials(true);
```

임의의 사이트가 자격증명을 실어 요청을 보낼 수 있는 조합이다.

#### P0-5. JWT 시크릿 및 DB 비밀번호 평문 커밋

`application.yaml` 에 서명키가 그대로 들어 있었다.

```yaml
jwt:
  secret: a1b2c3d4e5f6g7h8i9j0k1l2m3n4o5p6q7r8s9t0u1v2w3x4y5z6A1B2C3D4E5F6
```

git 이력에 남아 있으므로 **키 교체만으로는 부족하고, 이 값으로 발급된 토큰은 전부 무효화해야 한다.** docker 프로필에는 `root` / `rootpassword` 도 하드코딩되어 있었다.

#### P0-6. 첨부파일 경로 조작 위험

```java
Path file = Paths.get("uploads/leave/").resolve(fileName).normalize();
```

`.normalize()` 후 업로드 디렉터리 밖으로 벗어났는지 검사하지 않는다. 또한 이 API에는 본인 확인이 없어 **다른 사람의 휴가 첨부파일을 파일명만 알면 내려받을 수 있다** (`deleteApplication` 도 동일).

---

### 🟠 P1 — 기능 결함

#### P1-1. 권한 그룹 이름 불일치로 권한 체계 붕괴 ★

`CustomUserDetails` 와 `JwtTokenProvider` 가 찾는 이름과, Flyway 시드가 실제로 만든 이름이 다르다.

| 코드가 기대한 이름 | 부여 권한 | DB에 실제 존재? |
|---|---|---|
| `최고관리자` | `ROLE_ADMIN` | ✅ |
| `인사관리자` | `ROLE_HR` | ❌ (실제는 **`인사담당자`**) |
| `부서장` | `ROLE_MANAGER` | ❌ (실제는 **`수간호사`**) |
| — | — | `시스템 관리자` (V18 신설, 매핑 없음) |

마이그레이션 전체를 grep 한 결과 `인사관리자`·`부서장` 은 **단 한 번도 등장하지 않는다**. 결과적으로:

- 인사담당자·수간호사·시스템 관리자가 전부 `ROLE_USER` 로 떨어진다
- `@PreAuthorize("hasAuthority('ROLE_ADMIN')")` 가 걸린 근태 관리자 API 4개를, DB상 전체 권한을 가진 `시스템 관리자` 계정조차 호출할 수 없다
- `ROLE_HR`, `ROLE_MANAGER` 는 도달 불가능한 죽은 분기

#### P1-2. 휴가 신청이 결재 대기함에 표시되지 않음 ★

`ApprovalService.getPendingApprovals()` 가 `"확인중"` 으로 필터링한다.

```java
// 1. Leave Applications (status = "확인중")
List<LeaveApplication> pendingLeaves = leaveApplicationRepository.findAll().stream()
        .filter(l -> "확인중".equals(l.getStatus()))
```

그러나 실제 시스템이 쓰는 값은 전부 `"승인대기"` 다.

| 위치 | 값 |
|---|---|
| `LeaveApplication` 엔티티 기본값 | `승인대기` |
| `V16__create_leave_management_tables.sql` DEFAULT | `승인대기` |
| `LeaveService.updateStatus()` fallback | `승인대기` |
| 프론트 `types/leave.ts` 유니온 타입 | `"승인대기" \| "승인완료" \| "반려"` |

`"확인중"` 을 **쓰는 코드는 어디에도 없다.** 따라서 이 루프는 항상 0건이며, 전자결재를 통한 휴가 결재 경로는 사실상 죽어 있었다.

#### P1-3. 전자결재로 휴가를 승인해도 연차가 차감되지 않음 ★

```java
leave.changeStatus("승인완료", leave.getNote());
```

엔티티 상태만 직접 바꾼다. 잔여 연차 차감·복원 로직은 `LeaveService.updateStatus()` 안에만 있으므로, 이 경로로 승인된 휴가는 **연차를 소진하지 않는다.** 반려 시 복원도 마찬가지로 누락된다.

#### P1-4. 기안함에 전 직원의 인사발령이 노출

```java
// Add Appointments
List<Appointment> appts = appointmentRepository.findAll();
```

`drafterId` 와 무관하게 모든 발령을 담는다. 누구든 자기 기안함에서 **전 직원의 인사발령 이력(부서 이동, 직급 변경)** 을 볼 수 있었다. 더불어 탭 카운터(`inProgress`/`rejected`/`approved`)에는 발령이 포함되는데 `totalDrafts` 에는 빠져 있어 합계가 어긋난다.

#### P1-5. 당직 신청·승인이 전부 사번 1번으로 기록

```javascript
const requesterId = localStorage.getItem("employeeId") || "1";
```

`localStorage["employeeId"]` 를 **저장하는 코드가 프로젝트 전체에 존재하지 않는다** (로그인 시 저장하는 키는 `accessToken` 과 `userProfile` 뿐). 따라서 항상 fallback `"1"` 이 쓰이며, 스케줄 생성·자동편성·엔트리 수정·확정 4개 API가 전부 1번 직원 명의로 기록된다.

#### P1-6. 급여정보 페이지가 배포 환경에서 동작 불가

`PayrollInfoPage` / `PayrollModals` 가 절대 URL로 직접 호출한다.

```javascript
process.env.NEXT_PUBLIC_API_URL || "http://localhost:8080"
```

`docker-compose.yml` 에는 `NEXT_PUBLIC_API_URL` 이 정의되어 있지 않고 `BACKEND_URL` 만 있다. 따라서 컨테이너 배포 시 **브라우저가 자기 자신의 8080 포트**를 호출하게 된다. 다른 페이지들은 `next.config.ts` 의 rewrites 프록시를 쓰는데 이 페이지만 규약을 벗어나 있었다.

---

### 🟡 P2 — 품질 / 운영

| 항목 | 내용 |
|---|---|
| 전체 스캔 후 메모리 필터 | 서비스 계층 `findAll()` **23곳**. 특히 결재함은 요청 1회당 `approval_line` 전체를 4번 읽어 스트림으로 거른다 |
| 전역 예외 처리기 부재 | `@RestControllerAdvice` 가 없어 서비스가 던지는 `IllegalArgumentException` / `IllegalStateException` 이 전부 500 + 스택트레이스로 나감 |
| 프론트 401 미처리 | 만료 토큰이 localStorage에 남아 `AuthGuard` 는 통과하지만 모든 API가 실패해 빈 화면이 됨 |
| 방어 없는 문자열 처리 | `id.split("-")[1]` → `NumberFormatException`(500), `name.substring(0,1)` → 빈 이름 시 `StringIndexOutOfBounds` |
| 정크 파일 커밋 | `backend_logs.txt`(170KB), `fix_leavepage.py`, `frontend/fixer.js`, `backend/Test.java`(UTF-16 BOM 깨짐), `backend/BcryptTest.java` |
| `gradlew` 실행 권한 없음 | git 파일 모드 `100644` → `./gradlew` 가 `permission denied` |
| 미사용 코드 | `PayrollService` 의 `NATIONAL_PENSION_RATE`, `HEALTH_INSURANCE_RATE` 상수 |
| 테스트 부재 | `HrApplicationTests`(컨텍스트 로드) 1개뿐 |
| 프론트 타입 안정성 | `: any` 30곳, `useState<any>` 14곳, 사용자 피드백이 `alert()` 106곳 |
| 예외 삼킴 | 결재 완료 후 휴가/급여 연동 실패가 `log.error` 로만 남고 결재는 성공 처리됨 (데이터 정합성 위험) |

---

## 4. 수정 내역

### 4.1 보안

| # | 파일 | 변경 |
|---|---|---|
| P0-1,2 | `common/config/SecurityConfig.java` | `permitAll` 을 `/error`, `/auth/login` 으로 축소. `/common-codes/**`·`/payroll-settings/**` 는 **GET = 인증 필요**, **쓰기 = `ROLE_ADMIN`/`ROLE_HR`** |
| P0-3 | (미조치 — §5 참조) | 인가 모델 전환은 범위가 커서 별도 작업으로 분리 |
| P0-4 | `SecurityConfig.java` | `setAllowedOriginPatterns("*")` → `app.cors.allowed-origins` 주입. 허용 헤더도 `Authorization`/`Content-Type`/`Accept` 로 축소 |
| P0-5 | `application.yaml`, `docker-compose.yml`, `env.example` | `${JWT_SECRET:...}` 환경변수화. docker 프로필의 하드코딩 root 계정 제거 |
| P0-5 | `system/auth/jwt/JwtTokenProvider.java` | 시크릿이 32바이트 미만이면 **기동 시점에 예외를 던져 실패**시킴 (짧은 키로 조용히 뜨는 것 방지) |
| P0-6 | `leave/controller/LeaveController.java` | `file.startsWith(baseDir)` 검사 추가로 디렉터리 이탈 차단 |
| — | `SecurityConfig.java` | `authenticationEntryPoint`(401) / `accessDeniedHandler`(403) 분리 — 기본값은 둘 다 403이라 프론트가 세션 만료를 구분할 수 없었음 |

프론트엔드 대응:

- **신규** `services/authHeaders.ts` — `getAuthHeaders()` / `handleUnauthorized()` 공통 유틸
- `services/commonCodeService.ts` — 4개 함수 전부에 인증 헤더 + 401 처리 추가
- `PayrollInfoPage.tsx` / `PayrollModals.tsx` — fetch 13곳에 인증 헤더 부착 (DELETE 2곳은 헤더가 아예 없었음)

### 4.2 기능 결함

**P1-1 권한 매핑** — **신규** `system/auth/security/RoleMapper.java` 로 매핑을 일원화했다. 로그인 시점(`CustomUserDetails`)과 토큰 복원 시점(`JwtTokenProvider`)이 각자 다른 규칙을 갖고 있던 것이 근본 원인이다.

```java
"최고관리자"    → ROLE_ADMIN
"시스템 관리자" → ROLE_ADMIN
"인사담당자"    → ROLE_HR      // 기존: "인사관리자" (DB에 없음)
"수간호사"      → ROLE_MANAGER // 기존: "부서장"   (DB에 없음)
"일반직원"      → ROLE_USER
```

구버전 토큰이 권한 그룹명을 그대로 담고 있는 경우까지 `fromClaim()` 이 흡수한다. `auth` 클레임이 `null` 일 때의 NPE 도 함께 막았다.

**P1-2 상태 문자열** — `LeaveApplication` 에 상수를 정의하고 참조하도록 바꿨다.

```java
public static final String STATUS_PENDING  = "승인대기";
public static final String STATUS_APPROVED = "승인완료";
public static final String STATUS_REJECTED = "반려";
```

**P1-3 연차 차감** — 승인·반려 모두 `LeaveService.updateStatus()` 를 경유하도록 변경.

```java
// before
leave.changeStatus("승인완료", leave.getNote());
// after
leaveService.updateStatus(List.of(leaveId), LeaveApplication.STATUS_APPROVED, "전자결재 승인");
```

**P1-4 기안함 범위** — `findAll()` → `findByEmployeeId(drafterId)`. `totalDrafts` 도 `documents.size() + appts.size()` 로 탭 카운터와 모집단을 맞췄다.

**P1-5 당직 사번** — **신규** `utils/currentUser.ts` 의 `getCurrentEmployeeId()` 로 교체(4곳). 로그인 응답에 이미 있던 `employeeId` 를 `userProfile` 에서 읽는다. 값이 없으면 조용히 `1` 로 떨어지는 대신 사용자에게 재로그인을 안내한다.

**P1-6 API 경로** — `next.config.ts` 에 `/payroll-settings/:path*` rewrite 추가, 프론트는 **신규** `payrollSettingsApi.ts` 의 상대 경로 상수를 쓰도록 통일. 절대 URL 7곳 제거.

### 4.3 품질

| 항목 | 조치 |
|---|---|
| N+1 / 전체 스캔 | `ApprovalLineRepository` 에 `findByApproverIdAndStatus`, `findByApproverIdAndStatusIn`, `countProcessedBetween`(JPQL COUNT) 추가. `LeaveApplicationRepository.findByStatus`, `AppointmentRepository.findByEmployeeId` 추가. 결재함의 `approval_line` 전체 조회 4회를 제거 |
| 예외 처리 | **신규** `common/config/GlobalExceptionHandler.java` — 400(잘못된 입력) / 404(리소스 없음) / 409(상태 충돌) 구분, 내부 상세는 로그로만. 인증·인가 예외는 Security 로 다시 위임 |
| 방어 코드 | `parseEntityId()` — 잘못된 ID 형식을 500 대신 400으로. `initialOf()` — 빈 이름 대응 (6곳) |
| 정렬 NPE | `updatedAt` 정렬에 `Comparator.nullsLast` 적용 |
| 정크 파일 | 5개 삭제 + `.gitignore` 에 `*_logs.txt`, `*.log`, `fixer.js`, `fix_*.py` 추가 |
| 실행 권한 | `git update-index --chmod=+x backend/gradlew` (`100644` → `100755`) |
| 미사용 코드 | `PayrollService` 미사용 상수 2개 제거 |

### 4.4 변경 파일

```
신규 (5)
  backend/.../system/auth/security/RoleMapper.java
  backend/.../common/config/GlobalExceptionHandler.java
  frontend/src/services/authHeaders.ts
  frontend/src/utils/currentUser.ts
  frontend/src/component/dashboard/PayrollInfoPage/payrollSettingsApi.ts

삭제 (5)
  backend_logs.txt · fix_leavepage.py · frontend/fixer.js
  backend/Test.java · backend/BcryptTest.java

수정 (20)  — 백엔드 11 · 프론트 5 · 설정 4
```

---

## 5. 남은 과제

### 🔴 최우선 — 인가 모델 전환 (P0-3 미해결)

`approverId` / `drafterId` / `employeeId` / `requesterId` 를 쿼리 파라미터로 받는 구조가 그대로 남아 있다. **이번 수정으로 이 취약점은 해소되지 않았다.**

권장 방향:

1. `CustomUserDetails` 를 principal 로 쓰도록 `JwtTokenProvider.getAuthentication()` 수정 (현재는 Spring 기본 `User` 라 `employeeId` 를 꺼낼 수 없다)
2. 컨트롤러에서 `@RequestParam Long approverId` → `@AuthenticationPrincipal` 로 교체
3. 서비스 계층에 "본인 또는 권한자만" 검증 추가 (특히 `approveDocument`, `deleteApplication`, `downloadAttachment`)

`ApprovalController` 의 `TODO` 주석이 이미 같은 이야기를 하고 있다.

### 🟠 정책 결정 필요 — 급여 기준정보 조회 범위

`/payroll-settings` **조회**는 인증만 요구하도록 두었다. V15 시드에서 `일반직원`·`수간호사`에게도 `PAYROLL_INFO` 읽기 권한이 부여돼 있어, ADMIN/HR로 좁히면 해당 계정의 화면이 깨지기 때문이다.

다만 이 메뉴는 의미가 바뀌었다:

- V15 정의: **"급여 명세서 조회 — 월별 본인 급여 및 상여금 명세서 열람/발급"** (ESS 본인 조회)
- V33/V34 이후 실제 화면: **회사 기본급표·수당·공제 마스터 관리**

지금 페이지 성격대로라면 일반직원에게 보일 내용이 아니다. 다음 중 선택이 필요하다:

| 안 | 내용 |
|---|---|
| A | `/payroll-settings` 조회를 ADMIN/HR로 제한하고, 일반직원용 ESS 명세서 화면을 별도 분리 |
| B | 시드 마이그레이션에서 `일반직원`·`수간호사`의 `PAYROLL_INFO` 권한을 회수 |
| C | 현행 유지 (인증된 사용자면 회사 급여 기준정보 열람 가능) |

### 🟡 후속 권장

- `JWT_SECRET` 을 새 값으로 교체하고 기존 토큰 전량 무효화 (git 이력에 노출됨)
- 클라이언트 401 처리를 전체 서비스 계층으로 확대 (현재 `commonCodeService`, `PayrollInfoPage` 에만 적용)
- `alert()` 106곳을 토스트/인라인 에러로 대체
- 결재 후처리(휴가·급여 연동) 실패 시 롤백 또는 보상 트랜잭션 설계 — 현재는 로그만 남고 결재는 성공 처리
- 나머지 `findAll()` 20여 곳 정리, 목록 API에 페이지네이션 도입
- 통합 테스트 도입 (특히 권한 매트릭스 — 이번 P1-1 같은 결함은 테스트가 있었으면 즉시 잡혔다)

---

## 6. 참고 — 브랜치 상태

```bash
# upstream 추가 후 hmy-work2 확보
git remote add upstream https://github.com/hmy1304/SmartRAD-System-3team.git
git fetch upstream
git checkout -b hmy-work2 upstream/hmy-work2
```

보수 작업은 `qa-fix-20260731` 브랜치의 **작업 트리에만 존재하며 아직 커밋하지 않았다.**
