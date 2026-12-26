package com.spotwave.core.service;

import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.spotwave.common.enums.BaseCode;
import com.spotwave.common.exception.BaseException;
import com.spotwave.core.entity.Blog;
import com.spotwave.core.entity.BlogComments;
import com.spotwave.core.entity.User;
import com.spotwave.core.mapper.BlogCommentsMapper;
import com.spotwave.parameter.dto.BlogCommentCreateDto;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Discovery blog comment service.
 */
@Service
@RequiredArgsConstructor
public class BlogCommentsService extends ServiceImpl<BlogCommentsMapper, BlogComments> {

    private final BlogService blogService;
    private final UserService userService;

    @Transactional(rollbackFor = Exception.class)
    public BlogComments postComment(Long userId, BlogCommentCreateDto dto) {
        Blog blog = blogService.getById(dto.getBlogId());
        if (blog == null) {
            throw new BaseException(BaseCode.BLOG_NOT_EXIST);
        }
        BlogComments comment = BlogComments.builder()
                .userId(userId)
                .blogId(dto.getBlogId())
                .parentId(dto.getParentId() == null ? 0L : dto.getParentId())
                .answerId(dto.getAnswerId() == null ? 0L : dto.getAnswerId())
                .content(dto.getContent().trim())
                .liked(0)
                .status(0)
                .createTime(LocalDateTime.now())
                .updateTime(LocalDateTime.now())
                .build();
        save(comment);
        blogService.lambdaUpdate()
                .setSql("comments = comments + 1")
                .eq(Blog::getId, dto.getBlogId())
                .update();

        User author = userService.getById(userId);
        if (author != null) {
            comment.setNickName(author.getNickName());
            comment.setIcon(author.getIcon());
        }
        return comment;
    }

    public List<BlogComments> listByBlogId(Long blogId) {
        List<BlogComments> comments = lambdaQuery()
                .eq(BlogComments::getBlogId, blogId)
                .eq(BlogComments::getStatus, 0)
                .orderByDesc(BlogComments::getCreateTime)
                .list();
        if (comments.isEmpty()) {
            return comments;
        }
        Set<Long> userIds = comments.stream().map(BlogComments::getUserId).collect(Collectors.toSet());
        Map<Long, User> userMap = new HashMap<>();
        userService.listByIds(userIds).forEach(u -> userMap.put(u.getId(), u));
        for (BlogComments c : comments) {
            User u = userMap.get(c.getUserId());
            if (u != null) {
                c.setNickName(u.getNickName());
                c.setIcon(u.getIcon());
            }
        }
        return comments;
    }
}
