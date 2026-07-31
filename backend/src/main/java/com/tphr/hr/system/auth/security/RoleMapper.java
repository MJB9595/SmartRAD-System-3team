package com.tphr.hr.system.auth.security;

import java.util.Map;

/**
 * 권한 그룹(role_group.name) → Spring Security 권한 문자열 매핑.
 *
 * CustomUserDetails(로그인 시점)와 JwtTokenProvider(토큰 재구성 시점)가
 * 서로 다른 규칙을 쓰면 로그인 직후와 이후 요청의 권한이 달라지므로 여기서 일원화한다.
 * 키는 db/migration 에 실제로 시드된 권한 그룹명과 일치해야 한다.
 */
public final class RoleMapper {

    public static final String ROLE_ADMIN = "ROLE_ADMIN";
    public static final String ROLE_HR = "ROLE_HR";
    public static final String ROLE_MANAGER = "ROLE_MANAGER";
    public static final String ROLE_USER = "ROLE_USER";

    private static final Map<String, String> ROLE_BY_GROUP_NAME = Map.of(
            "최고관리자", ROLE_ADMIN,
            "시스템 관리자", ROLE_ADMIN,
            "인사담당자", ROLE_HR,
            "수간호사", ROLE_MANAGER,
            "일반직원", ROLE_USER
    );

    private RoleMapper() {
    }

    /** 권한 그룹명을 권한 문자열로 변환한다. 미등록 그룹은 최소 권한(ROLE_USER)으로 떨어진다. */
    public static String toAuthority(String roleGroupName) {
        if (roleGroupName == null || roleGroupName.isBlank()) {
            return ROLE_USER;
        }
        return ROLE_BY_GROUP_NAME.getOrDefault(roleGroupName.trim(), ROLE_USER);
    }

    /**
     * JWT 클레임에 담긴 값을 권한 문자열로 되돌린다.
     * 구버전 토큰에는 권한 그룹명이 그대로 들어있을 수 있어 둘 다 받는다.
     */
    public static String fromClaim(String claim) {
        if (claim == null || claim.isBlank()) {
            return ROLE_USER;
        }
        String trimmed = claim.trim();
        if (trimmed.startsWith("ROLE_")) {
            return trimmed;
        }
        return toAuthority(trimmed);
    }
}
