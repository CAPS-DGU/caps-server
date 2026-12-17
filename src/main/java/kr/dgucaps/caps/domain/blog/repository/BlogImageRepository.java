package kr.dgucaps.caps.domain.blog.repository;

import kr.dgucaps.caps.domain.blog.entity.BlogImage;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface BlogImageRepository extends JpaRepository<BlogImage, Integer> {

    boolean existsByFileUrl(String fileUrl);

    @Query("select bi.blogPost.member.id from BlogImage bi where bi.fileUrl = :fileUrl")
    List<Long> findOwnerIdsByFileUrl(@Param("fileUrl") String fileUrl);

    @Query("select count(bi) > 0 from BlogImage bi where bi.fileUrl = :fileUrl and bi.blogPost.id <> :blogId")
    boolean existsByFileUrlExcludingBlog(@Param("fileUrl") String fileUrl, @Param("blogId") Integer blogId);
}
