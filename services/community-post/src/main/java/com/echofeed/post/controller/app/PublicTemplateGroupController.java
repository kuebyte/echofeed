package com.echofeed.post.controller.app;

import com.echofeed.post.common.PostResponse;
import com.echofeed.post.common.TemplateAudienceDeserializer;
import com.echofeed.post.dto.templategroup.AvailableTemplateGroupReqDTO;
import com.echofeed.post.service.TemplateGroupService;
import com.echofeed.post.vo.common.ListVO;
import com.echofeed.post.vo.templategroup.TemplateGroupVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * C 端可用发帖封面模板组查询控制器（{@code /api/v1/template-groups}、{@code /api/v1/template-groups/available}）。
 */
@RestController
@RequiredArgsConstructor
public class PublicTemplateGroupController {

    private final TemplateGroupService templateGroupService;

    @GetMapping("/api/v1/template-groups")
    public PostResponse<ListVO<TemplateGroupVO>> getAvailable(
            @RequestParam(value = "target_audience", required = false) String targetAudience
    ) {
        Integer parsed = TemplateAudienceDeserializer.parseString(targetAudience);
        return PostResponse.ok(ListVO.of(templateGroupService.getAvailableByAudience(parsed)));
    }

    @PostMapping("/api/v1/template-groups/available")
    public PostResponse<ListVO<TemplateGroupVO>> postAvailable(
            @RequestBody(required = false) @Valid AvailableTemplateGroupReqDTO req
    ) {
        Integer audience = req != null ? req.getTargetAudience() : null;
        return PostResponse.ok(ListVO.of(templateGroupService.getAvailableByAudience(audience)));
    }
}
