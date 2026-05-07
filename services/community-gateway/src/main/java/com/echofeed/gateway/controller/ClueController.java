package com.echofeed.gateway.controller;

import io.github.kuebyte.base.security.context.UserContext;
import io.github.kuebyte.base.security.web.CurrentUser;
import com.echofeed.gateway.dto.SubmitClueReqDTO;
import com.echofeed.gateway.enums.AuthMode;
import com.echofeed.gateway.interceptor.GatewayAccess;
import com.echofeed.gateway.service.ClueService;
import com.echofeed.gateway.vo.ClueSubmitVO;
import com.echofeed.gateway.vo.GatewayResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.List;

/**
 * 社区投稿线索提交控制器：
 * 保留前端预签名直传 {@code images} / {@code image_urls} 提交方式（兼容 multipart/form-data 表单与 JSON 双入口），
 * 彻底移除未使用的 90MB Multipart 二进制图片入堆读取逻辑。
 */
@RestController
@RequestMapping("/api/v1/community")
@RequiredArgsConstructor
public class ClueController {

    private final ClueService clueService;

    /**
     * POST /api/v1/community/clues（application/json 入口）。
     */
    @PostMapping(value = "/clues", consumes = MediaType.APPLICATION_JSON_VALUE)
    @GatewayAccess(auth = AuthMode.REQUIRED, admission = true)
    public ResponseEntity<GatewayResponse<ClueSubmitVO>> submitJson(
            @RequestBody @Valid SubmitClueReqDTO request,
            @CurrentUser UserContext user
    ) {
        return GatewayResponses.ok(clueService.submitJson(request, user));
    }

    /**
     * POST /api/v1/community/clues（multipart/form-data 与表单文本字段入口，仅接收预签名图片 URL）。
     */
    @PostMapping(value = "/clues", consumes = {
            MediaType.MULTIPART_FORM_DATA_VALUE,
            MediaType.APPLICATION_FORM_URLENCODED_VALUE
    })
    @GatewayAccess(auth = AuthMode.REQUIRED, admission = true)
    public ResponseEntity<GatewayResponse<ClueSubmitVO>> submitForm(
            @RequestParam(value = "anonymousEnabled", required = false) List<String> anonymousEnabled,
            @RequestParam(value = "description", required = false) List<String> description,
            @RequestParam(value = "intent_tags", required = false) List<String> intentTags,
            @RequestParam(value = "contact_type", required = false) String contactType,
            @RequestParam(value = "contact_value", required = false) String contactValue,
            @RequestParam(value = "content_source", required = false) String contentSource,
            @RequestParam(value = "images", required = false) List<String> images,
            @RequestParam(value = "image_urls", required = false) List<String> imageUrls,
            @CurrentUser UserContext user
    ) {
        List<String> mergedImageUrls = mergeLists(images, imageUrls);
        return GatewayResponses.ok(clueService.submitForm(
                anonymousEnabled,
                description,
                intentTags,
                contactType,
                contactValue,
                contentSource,
                mergedImageUrls,
                user
        ));
    }

    private static List<String> mergeLists(List<String> primary, List<String> secondary) {
        if ((primary == null || primary.isEmpty()) && (secondary == null || secondary.isEmpty())) {
            return List.of();
        }
        List<String> merged = new ArrayList<>();
        if (primary != null) {
            merged.addAll(primary);
        }
        if (secondary != null) {
            merged.addAll(secondary);
        }
        return merged;
    }
}
