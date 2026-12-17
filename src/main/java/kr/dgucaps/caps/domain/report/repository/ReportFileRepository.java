package kr.dgucaps.caps.domain.report.repository;

import kr.dgucaps.caps.domain.report.entity.ReportFile;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface ReportFileRepository extends JpaRepository<ReportFile, Integer> {

    @Query("select rf.report.member.id from ReportFile rf where rf.fileUrl = :fileUrl")
    List<Long> findOwnerIdsByFileUrl(@Param("fileUrl") String fileUrl);
}
