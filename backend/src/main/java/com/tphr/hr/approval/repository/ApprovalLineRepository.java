package com.tphr.hr.approval.repository;

import com.tphr.hr.approval.entity.ApprovalLine;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface ApprovalLineRepository extends JpaRepository<ApprovalLine, Long> {
    
    // 특정 문서의 전체 결재선 조회 (순서대로)
    List<ApprovalLine> findByDocumentIdOrderBySequenceAsc(Long documentId);
    
    // 특정 문서에서 특정 결재자의 결재선 정보 조회
    Optional<ApprovalLine> findByDocumentIdAndApproverId(Long documentId, Long approverId);

    // 특정 결재자의 특정 상태 결재선 조회 (결재 대기함/완료함)
    List<ApprovalLine> findByApproverIdAndStatus(Long approverId, String status);

    List<ApprovalLine> findByApproverIdAndStatusIn(Long approverId, Collection<String> statuses);

    // 이번 달 처리 건수 집계 (전체 로딩 없이 DB 에서 센다)
    @Query("SELECT COUNT(l) FROM ApprovalLine l WHERE l.approver.id = :approverId "
            + "AND l.status IN :statuses AND l.updatedAt >= :from AND l.updatedAt < :to")
    long countProcessedBetween(@Param("approverId") Long approverId,
                               @Param("statuses") Collection<String> statuses,
                               @Param("from") LocalDateTime from,
                               @Param("to") LocalDateTime to);

    // 특정 문서의 전체 결재선 삭제
    void deleteByDocumentId(Long documentId);
}
