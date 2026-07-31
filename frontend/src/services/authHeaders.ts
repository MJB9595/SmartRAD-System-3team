/**
 * 서비스 계층 공통 인증 헤더.
 *
 * 백엔드가 /common-codes, /payroll-settings 를 포함한 모든 API 에 인증을 요구하므로
 * fetch 호출은 반드시 이 헤더를 붙여야 한다.
 */
export function getAuthHeaders(isMultipart = false): Record<string, string> {
  const headers: Record<string, string> = {
    Accept: "application/json",
  };

  if (!isMultipart) {
    headers["Content-Type"] = "application/json";
  }

  if (typeof window !== "undefined") {
    const token = localStorage.getItem("accessToken");
    if (token) {
      headers["Authorization"] = `Bearer ${token}`;
    }
  }

  return headers;
}

/**
 * 401(토큰 만료/누락) 응답을 감지해 로그인 화면으로 돌려보낸다.
 * 만료된 토큰이 localStorage 에 남아 화면이 빈 채로 멈추는 것을 막는다.
 * 세션이 끊긴 게 맞으면 true 를 돌려주므로 호출부는 추가 처리를 멈추면 된다.
 */
export function handleUnauthorized(res: Response): boolean {
  if (res.status !== 401) {
    return false;
  }
  if (typeof window !== "undefined") {
    localStorage.removeItem("accessToken");
    localStorage.removeItem("userProfile");
    window.location.href = "/login";
  }
  return true;
}
