package com.echofeed.post.controller.app;

import io.github.kuebyte.base.core.exception.BusinessException;
import io.github.kuebyte.base.security.context.UserContext;
import io.github.kuebyte.base.security.web.CurrentUser;
import com.echofeed.post.common.PostResponse;
import com.echofeed.post.dto.clue.SubmitClueReqDTO;
import com.echofeed.post.enums.PostErrorCode;
import com.echofeed.post.interceptor.OptionalUser;
import com.echofeed.post.service.ClueService;
import com.echofeed.post.vo.clue.ClueSubmitVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;

/**
 * C 端公开投稿线索提交控制器（{@code POST /api/v1/clues}，严格布尔校验通过强类型 DTO 反序列化器完成）。
 */
@RestController
@RequiredArgsConstructor
public class PublicClueController {

    private final ClueService clueService;

    @OptionalUser
    @PostMapping("/api/v1/clues")
    public PostResponse<ClueSubmitVO> submit(
            @CurrentUser(required = false) UserContext user,
            @RequestBody @Valid SubmitClueReqDTO req
    ) {
        long verifiedUid = (user != null && user.isAuthenticated() && user.getUserId() != null && user.getUserId() > 0L)
                ? user.getUserId()
                : 0L;
        long uid = verifiedUid > 0L ? verifiedUid : (req.getUserId() != null ? req.getUserId() : 0L);
        if (uid <= 0L) {
            throw new BusinessException(PostErrorCode.PARAM_INVALID, "missing user_id (neither in JWT nor in body)");
        }
        long spaceId = (user != null && user.getSpaceId() != null && user.getSpaceId() > 0L) ? user.getSpaceId() : 0L;
        long clueId = clueService.submitClue(req, uid, spaceId);
        return PostResponse.ok(new ClueSubmitVO(
                true,
                clueId,
                clueId,
                Instant.now().getEpochSecond(),
                Boolean.TRUE.equals(req.getAnonymousEnabled())
        ));
    }
}
