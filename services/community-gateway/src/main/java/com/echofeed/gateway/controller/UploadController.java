package com.echofeed.gateway.controller;

import com.echofeed.gateway.dto.UploadPresignReqDTO;
import com.echofeed.gateway.enums.AuthMode;
import com.echofeed.gateway.interceptor.GatewayAccess;
import com.echofeed.gateway.service.UploadService;
import com.echofeed.gateway.vo.GatewayResponse;
import com.echofeed.gateway.vo.UploadPresignVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * MinIO/S3 浏览器直传预签名控制器（兼容 JSON 与 Form 请求及 snake_case/camelCase 字段名）。
 */
@RestController
@RequestMapping("/api/v1/upload")
@RequiredArgsConstructor
public class UploadController {

    private final UploadService uploadService;

    /**
     * POST /api/v1/upload/universal-presigned-url（application/json 入口，需登录，无频道准入门禁）。
     */
    @PostMapping(value = "/universal-presigned-url", consumes = MediaType.APPLICATION_JSON_VALUE)
    @GatewayAccess(auth = AuthMode.REQUIRED, admission = false)
    public ResponseEntity<GatewayResponse<UploadPresignVO>> universalPresignedUrlJson(
            @RequestBody(required = false) @Valid UploadPresignReqDTO request
    ) {
        UploadPresignReqDTO effective = request != null ? request : new UploadPresignReqDTO();
        return GatewayResponses.ok(uploadService.generatePresignedUrl(effective));
    }

    /**
     * POST /api/v1/upload/universal-presigned-url（表单与查询参数兼容入口，需登录，无频道准入门禁）。
     */
    @PostMapping(value = "/universal-presigned-url", consumes = "!" + MediaType.APPLICATION_JSON_VALUE)
    @GatewayAccess(auth = AuthMode.REQUIRED, admission = false)
    public ResponseEntity<GatewayResponse<UploadPresignVO>> universalPresignedUrlForm(
            @RequestParam(value = "business_type", required = false) String businessType,
            @RequestParam(value = "businessType", required = false) String businessTypeCamel,
            @RequestParam(value = "file_name", required = false) String fileName,
            @RequestParam(value = "fileName", required = false) String fileNameCamel,
            @RequestParam(value = "content_type", required = false) String contentType,
            @RequestParam(value = "contentType", required = false) String contentTypeCamel,
            @RequestParam(value = "file_size", required = false) String fileSize,
            @RequestParam(value = "fileSize", required = false) String fileSizeCamel
    ) {
        return GatewayResponses.ok(uploadService.generatePresignedUrlFromForm(
                businessType,
                businessTypeCamel,
                fileName,
                fileNameCamel,
                contentType,
                contentTypeCamel,
                fileSize,
                fileSizeCamel
        ));
    }
}
