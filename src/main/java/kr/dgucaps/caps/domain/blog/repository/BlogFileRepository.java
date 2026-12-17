package kr.dgucaps.caps.domain.blog.repository;

import kr.dgucaps.caps.domain.blog.entity.BlogFile;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface BlogFileRepository extends JpaRepository<BlogFile, Integer> {

    boolean existsByFileUrl(String fileUrl);

    @Query("select bf.blogPost.member.id from BlogFile bf where bf.fileUrl = :fileUrl")
    List<Long> findOwnerIdsByFileUrl(@Param("fileUrl") String fileUrl);

    @Query("select count(bf) > 0 from BlogFile bf where bf.fileUrl = :fileUrl and bf.blogPost.id <> :blogId")
    boolean existsByFileUrlExcludingBlog(@Param("fileUrl") String fileUrl, @Param("blogId") Integer blogId);
}
