package com.tphr.hr.employee.repository;

import com.tphr.hr.employee.entity.Appointment;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;

public interface AppointmentRepository extends JpaRepository<Appointment, Long> {

    // 발령 이력 조회 (최신순)
    List<Appointment> findByEmployeeIdOrderByApplyDateDesc(Long employeeId);

    // 스케줄러/배치 처리 등을 위해 아직 반영되지 않은 발령 전체 조회
    List<Appointment> findByStatus(String status);

    // 스케줄러/배치 처리 등을 위해 아직 반영되지 않은 발령 중 적용일이 도래한 것
    List<Appointment> findByStatusAndAppliedFalseAndApplyDateLessThanEqual(String status, LocalDate date);

    // 특정 날짜 기준 일괄 적용 대상 조회
    List<Appointment> findByApplyDateAndAppliedFalse(LocalDate applyDate);

    // 기안함용: 발령 대상자 본인의 발령 건만 조회 (전 직원 발령이 남의 기안함에 노출되는 것을 막는다)
    List<Appointment> findByEmployeeId(Long employeeId);
}
