/**
 * 급여 기준정보 API 경로.
 *
 * 상대 경로를 쓰는 이유: next.config.ts 의 rewrites 가 이 경로를 BACKEND_URL 로 프록시한다.
 * 절대 URL(http://localhost:8080)을 쓰면 Docker/배포 환경에서 브라우저가
 * 자기 자신의 8080 을 호출하게 되어 깨진다.
 */
export const PAYROLL_SETTINGS_API = "/payroll-settings";
