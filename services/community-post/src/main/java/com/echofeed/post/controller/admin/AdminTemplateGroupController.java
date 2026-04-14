package com.echofeed.post.controller.admin;

import io.github.kuebyte.base.security.context.UserContext;
import io.github.kuebyte.base.security.web.CurrentUser;
import com.echofeed.post.common.PostResponse;
import com.echofeed.post.dto.templategroup.CheckTemplateGroupNameReqDTO;
import com.echofeed.post.dto.templategroup.CreateTemplateGroupReqDTO;
import com.echofeed.post.dto.templategroup.DeleteTemplateItemsReqDTO;
import com.echofeed.post.dto.templategroup.ListTemplateGroupReqDTO;
import com.echofeed.post.dto.templategroup.TemplateGroupIdReqDTO;
import com.echofeed.post.dto.templategroup.TemplateGroupStatusReqDTO;
import com.echofeed.post.dto.templategroup.UpdateTemplateGroupReqDTO;
import com.echofeed.post.dto.templategroup.UploadTemplateItemsReqDTO;
import com.echofeed.post.enums.TemplateGroupStatus;
import com.echofeed.post.interceptor.RequireAdmin;
import com.echofeed.post.service.TemplateGroupService;
import com.echofeed.post.vo.common.PageListVO;
import com.echofeed.post.vo.common.SuccessVO;
import com.echofeed.post.vo.templategroup.TemplateGroupNameCheckVO;
import com.echofeed.post.vo.templategroup.TemplateGroupVO;
import com.echofeed.post.vo.templategroup.UploadTemplateItemsVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * 管理端发帖模板组控制器（{@code /api/admin/v1/template-groups/*}，类级 {@link RequireAdmin} 鉴权）。
 */
@RestController
@RequireAdmin
@RequiredArgsConstructor
public class AdminTemplateGroupController {

    private final TemplateGroupService templateGroupService;

    @PostMapping({"/api/admin/v1/template-groups", "/api/admin/v1/template-groups/create"})
    public PostResponse<TemplateGroupVO> create(
            @CurrentUser UserContext admin,
            @RequestBody @Valid CreateTemplateGroupReqDTO req
    ) {
        return PostResponse.ok(templateGroupService.create(req, admin.getUserId()));
    }

    @PostMapping("/api/admin/v1/template-groups/list")
    public PostResponse<PageListVO<TemplateGroupVO>> list(
            @RequestBody(required = false) @Valid ListTemplateGroupReqDTO req
    ) {
        return PostResponse.ok(templateGroupService.listAdmin(req));
    }

    @PostMapping("/api/admin/v1/template-groups/detail")
    public PostResponse<TemplateGroupVO> detail(@RequestBody @Valid TemplateGroupIdReqDTO req) {
        return PostResponse.ok(templateGroupService.getDetail(req.getId()));
    }

    @PostMapping("/api/admin/v1/template-groups/update")
    public PostResponse<TemplateGroupVO> update(
            @CurrentUser UserContext admin,
            @RequestBody @Valid UpdateTemplateGroupReqDTO req
    ) {
        return PostResponse.ok(templateGroupService.update(req, admin.getUserId()));
    }

    @PostMapping("/api/admin/v1/template-groups/upload-items")
    public PostResponse<UploadTemplateItemsVO> uploadItems(
            @CurrentUser UserContext admin,
            @RequestBody @Valid UploadTemplateItemsReqDTO req
    ) {
        return PostResponse.ok(templateGroupService.uploadItems(req, admin.getUserId()));
    }

    @PostMapping("/api/admin/v1/template-groups/delete-items")
    public PostResponse<SuccessVO> deleteItems(
            @CurrentUser UserContext admin,
            @RequestBody @Valid DeleteTemplateItemsReqDTO req
    ) {
        templateGroupService.deleteItems(req, admin.getUserId());
        return PostResponse.ok(SuccessVO.ok());
    }

    @PostMapping("/api/admin/v1/template-groups/status")
    public PostResponse<SuccessVO> updateStatus(
            @CurrentUser UserContext admin,
            @RequestBody @Valid TemplateGroupStatusReqDTO req
    ) {
        int status = req.getStatus() != null ? req.getStatus().intValue() : 0;
        templateGroupService.updateStatus(req.getId(), status, admin.getUserId());
        return PostResponse.ok(SuccessVO.ok());
    }

    @PostMapping("/api/admin/v1/template-groups/enable")
    public PostResponse<SuccessVO> enable(
            @CurrentUser UserContext admin,
            @RequestBody @Valid TemplateGroupIdReqDTO req
    ) {
        templateGroupService.updateStatus(req.getId(), TemplateGroupStatus.ENABLED.getCode(), admin.getUserId());
        return PostResponse.ok(SuccessVO.ok());
    }

    @PostMapping("/api/admin/v1/template-groups/disable")
    public PostResponse<SuccessVO> disable(
            @CurrentUser UserContext admin,
            @RequestBody @Valid TemplateGroupIdReqDTO req
    ) {
        templateGroupService.updateStatus(req.getId(), TemplateGroupStatus.DISABLED.getCode(), admin.getUserId());
        return PostResponse.ok(SuccessVO.ok());
    }

    @PostMapping("/api/admin/v1/template-groups/delete")
    public PostResponse<SuccessVO> delete(
            @CurrentUser UserContext admin,
            @RequestBody @Valid TemplateGroupIdReqDTO req
    ) {
        templateGroupService.delete(req.getId(), admin.getUserId());
        return PostResponse.ok(SuccessVO.ok());
    }

    @PostMapping("/api/admin/v1/template-groups/check-name")
    public PostResponse<TemplateGroupNameCheckVO> checkName(
            @RequestBody @Valid CheckTemplateGroupNameReqDTO req
    ) {
        boolean dup = templateGroupService.isNameDuplicate(req.getName(), req.getExcludeId());
        return PostResponse.ok(new TemplateGroupNameCheckVO(dup, !dup));
    }
}
