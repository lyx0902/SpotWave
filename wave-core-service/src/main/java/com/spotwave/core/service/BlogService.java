package com.spotwave.core.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.spotwave.common.constant.LockConstants;
import com.spotwave.common.constant.WaveConstants;
import com.spotwave.common.enums.BaseCode;
import com.spotwave.common.exception.BaseException;
import com.spotwave.core.context.UserHolder;
import com.spotwave.core.entity.Blog;
import com.spotwave.core.entity.User;
import com.spotwave.core.mapper.BlogMapper;
import com.spotwave.core.search.SearchSyncProducer;
import com.spotwave.parameter.dto.BlogCreateDto;
import com.spotwave.parameter.dto.UserDto;
import com.spotwave.parameter.vo.ScrollResultVo;
import com.spotwave.redis.core.RedisCache;
import com.spotwave.redis.core.RedisKeyBuild;
import com.spotwave.redis.core.RedisKeyManage;
import com.spotwave.redisson.common.enums.LockType;
import com.spotwave.redisson.lock.core.ServiceLockTool;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.ZSetOperations;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Discovery blog service providing publishing, ZSet TopN likers leaderboard, and follower Feed scroll pagination.
 */
@Service
@RequiredArgsConstructor
public class BlogService extends ServiceImpl<BlogMapper, Blog> {

    private final RedisCache redisCache;
    private final UserService userService;
    private final UserInfoService userInfoService;
    private final FollowService followService;
    private SearchSyncProducer searchSyncProducer;
    private ServiceLockTool serviceLockTool;

    @Autowired(required = false)
    public void setSearchSyncProducer(SearchSyncProducer searchSyncProducer) {
        this.searchSyncProducer = searchSyncProducer;
    }

    @Autowired(required = false)
    public void setServiceLockTool(ServiceLockTool serviceLockTool) {
        this.serviceLockTool = serviceLockTool;
    }

    @Transactional(rollbackFor = Exception.class)
    public Long saveBlog(Long userId, BlogCreateDto dto) {
        Blog blog = Blog.builder()
                .shopId(dto.getShopId())
                .userId(userId)
                .title(dto.getTitle())
                .images(dto.getImages())
                .content(dto.getContent())
                .liked(0)
                .comments(0)
                .createTime(LocalDateTime.now())
                .updateTime(LocalDateTime.now())
                .build();
        save(blog);

        Long blogId = blog.getId();
        List<Long> followers = followService.listFollowerIds(userId);
        double score = System.currentTimeMillis();
        runAfterCommit(() -> {
            for (Long followerId : followers) {
                RedisKeyBuild feedKey = RedisKeyBuild.createRedisKey(RedisKeyManage.FEED_INBOX, followerId);
                redisCache.zAdd(feedKey, String.valueOf(blogId), score);
            }
            if (searchSyncProducer != null) {
                searchSyncProducer.emitUpsert("BLOG", blogId);
            }
        });
        return blogId;
    }

    public Blog queryBlogById(Long id) {
        Blog blog = getById(id);
        if (blog == null) {
            throw new BaseException(BaseCode.BLOG_NOT_EXIST);
        }
        enrichBlogMetadata(blog);
        return blog;
    }

    public List<Blog> queryHotBlog(Integer current) {
        int pageNum = current == null || current < 1 ? 1 : current;
        List<Blog> records = lambdaQuery()
                .orderByDesc(Blog::getLiked)
                .orderByDesc(Blog::getCreateTime)
                .page(new Page<>(pageNum, WaveConstants.DEFAULT_PAGE_SIZE))
                .getRecords();
        records.forEach(this::enrichBlogMetadata);
        return records;
    }

    public List<Blog> queryUserBlogs(Long userId, Integer current) {
        int pageNum = current == null || current < 1 ? 1 : current;
        List<Blog> records = lambdaQuery()
                .eq(Blog::getUserId, userId)
                .orderByDesc(Blog::getCreateTime)
                .page(new Page<>(pageNum, WaveConstants.DEFAULT_PAGE_SIZE))
                .getRecords();
        records.forEach(this::enrichBlogMetadata);
        return records;
    }

    @Transactional(rollbackFor = Exception.class)
    public boolean toggleLikeBlog(Long blogId, Long userId) {
        if (serviceLockTool != null) {
            return serviceLockTool.execute(LockType.REENTRANT, LockConstants.SHOP_CACHE_REBUILD,
                    new String[]{"blog_like:" + blogId + ":" + userId}, () -> doToggleLikeBlog(blogId, userId));
        }
        return doToggleLikeBlog(blogId, userId);
    }

    private boolean doToggleLikeBlog(Long blogId, Long userId) {
        Blog blog = getById(blogId);
        if (blog == null) {
            throw new BaseException(BaseCode.BLOG_NOT_EXIST);
        }
        RedisKeyBuild likedKey = RedisKeyBuild.createRedisKey(RedisKeyManage.BLOG_LIKED, blogId);
        Double score = redisCache.zScore(likedKey, String.valueOf(userId));
        if (score == null) {
            boolean updated = lambdaUpdate()
                    .setSql("liked = liked + 1")
                    .eq(Blog::getId, blogId)
                    .update();
            if (updated) {
                long ts = System.currentTimeMillis();
                runAfterCommit(() -> {
                    redisCache.zAdd(likedKey, String.valueOf(userId), ts);
                    if (searchSyncProducer != null) {
                        searchSyncProducer.emitUpsert("BLOG", blogId);
                    }
                });
            }
            return true;
        } else {
            boolean updated = lambdaUpdate()
                    .setSql("liked = IF(liked > 0, liked - 1, 0)")
                    .eq(Blog::getId, blogId)
                    .update();
            if (updated) {
                runAfterCommit(() -> {
                    redisCache.zRemove(likedKey, String.valueOf(userId));
                    if (searchSyncProducer != null) {
                        searchSyncProducer.emitUpsert("BLOG", blogId);
                    }
                });
            }
            return false;
        }
    }

    /**
     * Returns TopN earliest likers for a discovery blog using Redis ZSet ranking.
     */
    public List<UserDto> queryTopBlogLikes(Long blogId, int topN) {
        int limit = Math.max(1, Math.min(topN, 20));
        RedisKeyBuild likedKey = RedisKeyBuild.createRedisKey(RedisKeyManage.BLOG_LIKED, blogId);
        Set<String> topUserIds = redisCache.zRange(likedKey, 0, limit - 1L);
        if (topUserIds == null || topUserIds.isEmpty()) {
            return Collections.emptyList();
        }
        List<Long> ids = topUserIds.stream().map(Long::valueOf).toList();
        List<User> users = userService.listByIds(ids);
        Map<Long, User> userMap = new HashMap<>();
        users.forEach(u -> userMap.put(u.getId(), u));

        List<UserDto> ordered = new ArrayList<>(ids.size());
        for (Long id : ids) {
            User u = userMap.get(id);
            if (u != null) {
                ordered.add(UserDto.builder()
                        .id(u.getId())
                        .nickName(u.getNickName())
                        .icon(u.getIcon())
                        .level(userInfoService.getMemberLevel(u.getId()))
                        .build());
            }
        }
        return ordered;
    }

    /**
     * Cursor-based scroll pagination over the user's Redis ZSet follower feed inbox.
     */
    public ScrollResultVo<Blog> queryBlogOfFollow(Long userId, Long maxTime, Integer offset) {
        long max = (maxTime == null || maxTime <= 0) ? System.currentTimeMillis() : maxTime;
        int safeOffset = (offset == null || offset < 0) ? 0 : offset;

        RedisKeyBuild feedKey = RedisKeyBuild.createRedisKey(RedisKeyManage.FEED_INBOX, userId);
        Set<ZSetOperations.TypedTuple<String>> tuples =
                redisCache.zReverseRangeByScoreWithScores(feedKey, 0, max, safeOffset, 5);
        if (tuples == null || tuples.isEmpty()) {
            return ScrollResultVo.<Blog>builder()
                    .list(Collections.emptyList())
                    .minTime(max)
                    .offset(0)
                    .build();
        }

        List<Long> ids = new ArrayList<>(tuples.size());
        long minTime = 0L;
        int nextOffset = 1;
        for (ZSetOperations.TypedTuple<String> tuple : tuples) {
            if (tuple.getValue() == null || tuple.getScore() == null) {
                continue;
            }
            ids.add(Long.valueOf(tuple.getValue()));
            long ts = tuple.getScore().longValue();
            if (ts == minTime) {
                nextOffset++;
            } else {
                minTime = ts;
                nextOffset = 1;
            }
        }
        // Accumulate previous offset when entire page falls on the same millisecond score (prevents infinite loop)
        if (minTime == max) {
            nextOffset = safeOffset + nextOffset;
        }

        List<Blog> blogs = ids.isEmpty() ? Collections.emptyList() : listByIds(ids);
        Map<Long, Blog> blogMap = new HashMap<>();
        for (Blog b : blogs) {
            enrichBlogMetadata(b);
            blogMap.put(b.getId(), b);
        }
        List<Blog> ordered = new ArrayList<>(ids.size());
        for (Long id : ids) {
            Blog b = blogMap.get(id);
            if (b != null) {
                ordered.add(b);
            }
        }

        return ScrollResultVo.<Blog>builder()
                .list(ordered)
                .minTime(minTime)
                .offset(nextOffset)
                .build();
    }

    private void enrichBlogMetadata(Blog blog) {
        if (blog == null) {
            return;
        }
        User author = userService.getById(blog.getUserId());
        if (author != null) {
            blog.setName(author.getNickName());
            blog.setIcon(author.getIcon());
        }
        Long currentUserId = UserHolder.getUserId();
        if (currentUserId != null) {
            RedisKeyBuild likedKey = RedisKeyBuild.createRedisKey(RedisKeyManage.BLOG_LIKED, blog.getId());
            blog.setIsLike(redisCache.zScore(likedKey, String.valueOf(currentUserId)) != null);
        } else {
            blog.setIsLike(Boolean.FALSE);
        }
    }

    private void runAfterCommit(Runnable action) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    action.run();
                }
            });
        } else {
            action.run();
        }
    }
}
