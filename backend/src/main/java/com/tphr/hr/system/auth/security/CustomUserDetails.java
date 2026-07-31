package com.tphr.hr.system.auth.security;

import com.tphr.hr.employee.entity.Employee;
import lombok.Getter;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import java.util.Collection;
import java.util.Collections;

@Getter
public class CustomUserDetails implements UserDetails {

    private final Employee employee;

    public CustomUserDetails(Employee employee) {
        this.employee = employee;
    }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        // 권한 그룹(RoleGroup) 이름을 RoleMapper 로 변환한다.
        // 미소속이거나 미등록 그룹이면 최소 권한(ROLE_USER)이 된다.
        String roleName = (employee.getRoleGroup() != null)
                ? employee.getRoleGroup().getName()
                : null;

        return Collections.singletonList(new SimpleGrantedAuthority(RoleMapper.toAuthority(roleName)));
    }

    @Override
    public String getPassword() {
        return employee.getPassword();
    }

    @Override
    public String getUsername() {
        // 인증의 주체(Subject)는 사번(empNo)으로 설정
        return employee.getEmpNo();
    }

    @Override
    public boolean isAccountNonExpired() {
        return true;
    }

    @Override
    public boolean isAccountNonLocked() {
        return "ACTIVE".equals(employee.getAccountStatus());
    }

    @Override
    public boolean isCredentialsNonExpired() {
        return true;
    }

    @Override
    public boolean isEnabled() {
        return "ACTIVE".equals(employee.getAccountStatus());
    }
}
