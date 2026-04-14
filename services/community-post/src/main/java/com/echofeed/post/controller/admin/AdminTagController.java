package com.echofeed.post.controller.admin;

import com.echofeed.post.common.PostResponse;
import com.echofeed.post.dto.tag.CreateTagCategoryReqDTO;
import com.echofeed.post.dto.tag.CreateTagReqDTO;
import com.echofeed.post.dto.tag.ListTagsReqDTO;
import com.echofeed.post.dto.tag.TagStatusReqDTO;
import com.echofeed.post.dto.tag.TagTreeReqDTO;
import com.echofeed.post.dto.tag.UpdateTagCategoryReqDTO;
import com.echofeed.post.dto.tag.UpdateTagReqDTO;
import com.echofeed.post.interceptor.RequireAdmin;
import com.echofeed.post.service.TagService;
import com.echofeed.post.vo.common.ListVO;
import com.echofeed.post.vo.common.PageListVO;
import com.echofeed.post.vo.common.SuccessVO;
import com.echofeed.post.vo.tag.TagCategoryVO;
import com.echofeed.post.vo.tag.TagTreeNodeVO;
import com.echofeed.post.vo.tag.TagWithCountVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 管理端标签与分类控制器（{@code /api/admin/v1/tags/*}，类级 {@link RequireAdmin} 鉴权）。
 */
@RestController
@RequireAdmin
@RequiredArgsConstructor
public class AdminTagController {

    private final TagService tagService;

    @PostMapping("/api/admin/v1/tags/categories")
    public PostResponse<TagCategoryVO> createCategory(@RequestBody @Valid CreateTagCategoryReqDTO req) {
        return PostResponse.ok(tagService.createCategory(req));
    }

    @PostMapping("/api/admin/v1/tags/categories/update")
    public PostResponse<TagCategoryVO> updateCategory(@RequestBody @Valid UpdateTagCategoryReqDTO req) {
        return PostResponse.ok(tagService.updateCategory(req));
    }

    @PostMapping("/api/admin/v1/tags")
    public PostResponse<TagWithCountVO> createTag(@RequestBody @Valid CreateTagReqDTO req) {
        return PostResponse.ok(tagService.createTag(req));
    }

    @PostMapping("/api/admin/v1/tags/list")
    public PostResponse<PageListVO<TagWithCountVO>> listTags(
            @RequestBody(required = false) @Valid ListTagsReqDTO req
    ) {
        List<TagWithCountVO> list = tagService.listTags(req);
        return PostResponse.ok(PageListVO.of(list, list.size()));
    }

    @PostMapping("/api/admin/v1/tags/update")
    public PostResponse<TagWithCountVO> updateTag(@RequestBody @Valid UpdateTagReqDTO req) {
        return PostResponse.ok(tagService.updateTag(req));
    }

    @PostMapping("/api/admin/v1/tags/status")
    public PostResponse<SuccessVO> updateTagStatus(@RequestBody @Valid TagStatusReqDTO req) {
        tagService.changeTagStatus(req.getId(), req.getAction());
        return PostResponse.ok(SuccessVO.ok());
    }

    @PostMapping("/api/admin/v1/tags/tree")
    public PostResponse<ListVO<TagTreeNodeVO>> adminTagTree(
            @RequestBody(required = false) @Valid TagTreeReqDTO req
    ) {
        Integer audience = req != null ? req.getTargetAudience() : null;
        return PostResponse.ok(ListVO.of(tagService.getTagTree(audience)));
    }
}
