"use client";

/**
 * 로그인 시 localStorage["userProfile"]에 저장된 로그인 응답에서 현재 사용자 정보를 꺼낸다.
 *
 * 주의: localStorage["employeeId"] 라는 키는 어디서도 저장하지 않는다.
 * 그 키를 읽으면 항상 fallback 값으로 떨어져 모든 요청이 같은 사번으로 기록된다.
 */
export interface CurrentUser {
  employeeId: number;
  empNo: string;
  name: string;
  departmentName?: string | null;
  positionName?: string | null;
  roleGroupName?: string | null;
}

export function getCurrentUser(): CurrentUser | null {
  if (typeof window === "undefined") return null;
  try {
    const raw = localStorage.getItem("userProfile");
    if (!raw) return null;
    const parsed = JSON.parse(raw);
    if (typeof parsed?.employeeId !== "number") return null;
    return parsed as CurrentUser;
  } catch {
    return null;
  }
}

/** 현재 로그인 사용자의 employeeId. 로그인 정보가 없으면 null. */
export function getCurrentEmployeeId(): number | null {
  return getCurrentUser()?.employeeId ?? null;
}
