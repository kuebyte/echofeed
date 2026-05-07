package com.echofeed.gateway.service;

import io.github.kuebyte.base.core.exception.BusinessException;
import io.github.kuebyte.base.storage.ObjectStorageClient;
import io.github.kuebyte.base.storage.PresignPutResult;
import io.github.kuebyte.base.storage.StorageProperties;
import com.echofeed.gateway.config.DynamicGatewayConfig;
import com.echofeed.gateway.config.GatewayDynamicConfigService;
import com.echofeed.gateway.constant.CommunityConstants;
import com.echofeed.gateway.dto.UploadPresignReqDTO;
import com.echofeed.gateway.enums.GatewayErrorCode;
import com.echofeed.gateway.metrics.GatewayMetrics;
import com.echofeed.gateway.vo.UploadPresignVO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 媒体对象存储浏览器直传预签名服务（基于 {@code base-storage-starter} 双 Endpoint S3Presigner）。
 */
@Slf4j
@Service
public class UploadService {

    public static final String BUSINESS_TYPE_COMMUNITY_CLUE = "community_clue";
    public static final String BUSINESS_TYPE_COMMUNITY_POST = "community_post";
    public static final String BUSINESS_TYPE_COMMUNITY_AVATAR = "community_avatar";
    public static final String BUSINESS_TYPE_COMMUNITY_MEDIA = "community_media";

    private static final long DEFAULT_PRESIGN_TTL_SECONDS = 900L;
    private static final long DEFAULT_MAX_FILE_SIZE = 100L * 1024L * 1024L;
    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("yyyyMMdd");
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private static final Map<String, String> BUSINESS_TYPE_PREFIX = Map.of(
            BUSINESS_TYPE_COMMUNITY_CLUE, "community/clue",
            BUSINESS_TYPE_COMMUNITY_POST, "community/post",
            BUSINESS_TYPE_COMMUNITY_AVATAR, "community/avatar",
            BUSINESS_TYPE_COMMUNITY_MEDIA, "community/media"
    );

    /**
     * 受支持的安全媒体格式单一事实表：集中维护规范后缀、别名后缀与标准 MIME 映射。
     */
    private enum SupportedMediaFormat {
        JPEG("image/jpeg", ".jpg", ".jpg", ".jpeg"),
        PNG("image/png", ".png", ".png"),
        WEBP("image/webp", ".webp", ".webp"),
        GIF("image/gif", ".gif", ".gif"),
        MP4("video/mp4", ".mp4", ".mp4"),
        QUICKTIME("video/quicktime", ".mov", ".mov"),
        WEBM("video/webm", ".webm", ".webm");

        private final String contentType;
        private final String canonicalExt;
        private final List<String> acceptedExtensions;

        SupportedMediaFormat(String contentType, String canonicalExt, String... acceptedExtensions) {
            this.contentType = contentType;
            this.canonicalExt = canonicalExt;
            this.acceptedExtensions = List.of(acceptedExtensions);
        }

        static SupportedMediaFormat fromExtension(String lowerExt) {
            for (SupportedMediaFormat format : values()) {
                if (format.acceptedExtensions.contains(lowerExt)) {
                    return format;
                }
            }
            return null;
        }

        static SupportedMediaFormat fromContentType(String lowerContentType) {
            for (SupportedMediaFormat format : values()) {
                if (format.contentType.equals(lowerContentType)) {
                    return format;
                }
            }
            return null;
        }

        static List<String> defaultAllowedContentTypes() {
            return Arrays.stream(values()).map(f -> f.contentType).toList();
        }
    }

    private final ObjectStorageClient storageClient;
    private final StorageProperties storageProperties;
    private final GatewayDynamicConfigService dynamicConfig;
    private final GatewayMetrics metrics;
    private final Clock clock;

    @Autowired
    public UploadService(
            ObjectProvider<ObjectStorageClient> storageClientProvider,
            ObjectProvider<StorageProperties> storagePropertiesProvider,
            GatewayDynamicConfigService dynamicConfig,
            ObjectProvider<GatewayMetrics> metricsProvider,
            ObjectProvider<Clock> clockProvider
    ) {
        this(
                storageClientProvider != null ? storageClientProvider.getIfAvailable() : null,
                storagePropertiesProvider != null ? storagePropertiesProvider.getIfAvailable() : null,
                dynamicConfig,
                metricsProvider != null ? metricsProvider.getIfAvailable(GatewayMetrics::noop) : GatewayMetrics.noop(),
                clockProvider != null ? clockProvider.getIfAvailable(() -> Clock.system(CommunityConstants.DEFAULT_ZONE))
                        : Clock.system(CommunityConstants.DEFAULT_ZONE)
        );
    }

    public UploadService(
            ObjectStorageClient storageClient,
            StorageProperties storageProperties,
            GatewayDynamicConfigService dynamicConfig,
            GatewayMetrics metrics,
            Clock clock
    ) {
        this.storageClient = storageClient;
        this.storageProperties = storageProperties;
        this.dynamicConfig = dynamicConfig;
        this.metrics = metrics != null ? metrics : GatewayMetrics.noop();
        this.clock = clock != null ? clock : Clock.system(CommunityConstants.DEFAULT_ZONE);
    }

    /**
     * 校验业务类型、文件大小与 MIME/后缀白名单并生成 MinIO/S3 HTTP PUT 预签名响应视图。
     */
    public UploadPresignVO generatePresignedUrl(UploadPresignReqDTO req) {
        long startMs = System.currentTimeMillis();
        boolean ok = false;
        try {
            if (req == null) {
                throw new BusinessException(GatewayErrorCode.INVALID_PARAMS, "参数错误：请求体格式非法", "invalid_params");
            }
            String fileName = trimToEmpty(req.getFileName());
            String contentType = trimToEmpty(req.getContentType());
            if (fileName.isEmpty() && contentType.isEmpty()) {
                throw new BusinessException(GatewayErrorCode.INVALID_PARAMS,
                        "参数错误：file_name 或 content_type 至少填写一项", "invalid_params");
            }
            String bizType = trimToEmpty(req.getBusinessType());
            if (bizType.isEmpty()) {
                bizType = BUSINESS_TYPE_COMMUNITY_MEDIA;
            }
            String prefix = BUSINESS_TYPE_PREFIX.get(bizType);
            if (prefix == null) {
                throw new BusinessException(GatewayErrorCode.INVALID_PARAMS,
                        "参数错误：不支持的 business_type", "invalid_params");
            }

            long fileSize = req.getFileSize() != null ? req.getFileSize() : 0L;
            if (fileSize < 0L) {
                throw new BusinessException(GatewayErrorCode.INVALID_PARAMS,
                        "参数错误：file_size 不能为负数", "invalid_params");
            }
            long maxFileSize = effectiveMaxFileSize();
            if (maxFileSize > 0L && fileSize > maxFileSize) {
                log.warn("上传文件大小超限 file_size={} max={}", fileSize, maxFileSize);
                throw new BusinessException(GatewayErrorCode.INVALID_PARAMS,
                        "参数错误：文件大小超出限制", "invalid_params");
            }

            SupportedMediaFormat media = resolveMediaFormat(fileName, contentType);
            if (media == null) {
                log.warn("非法媒体文件类型 file_name={} content_type={}", fileName, contentType);
                throw new BusinessException(GatewayErrorCode.INVALID_PARAMS,
                        "参数错误：不支持的文件类型或后缀与 MIME 不匹配", "invalid_params");
            }

            if (storageClient == null) {
                throw new BusinessException(GatewayErrorCode.UPSTREAM_UNAVAILABLE,
                        "对象存储客户端未就绪", "upstream_unavailable");
            }

            String objectKey = buildObjectKey(prefix, media.canonicalExt);
            long ttlSec = effectivePresignTtlSeconds();
            PresignPutResult res = storageClient.presignPutObject(objectKey, media.contentType, ttlSec);
            if (res == null) {
                throw new BusinessException(GatewayErrorCode.UPSTREAM_UNAVAILABLE,
                        "预签名结果为空", "upstream_unavailable");
            }

            String method = (res.method() != null && !res.method().isBlank()) ? res.method() : "PUT";
            long expireAt = res.expireAt() > 0L
                    ? res.expireAt() : Instant.now(clock).plusSeconds(ttlSec).getEpochSecond();
            String publicUrl = (res.publicUrl() != null && !res.publicUrl().isBlank())
                    ? res.publicUrl() : storageClient.publicUrl(objectKey);

            ok = true;
            return new UploadPresignVO(
                    res.uploadUrl(),
                    method,
                    objectKey,
                    publicUrl,
                    res.headers() != null ? res.headers() : Map.of(),
                    expireAt
            );
        } finally {
            metrics.recordUploadPresign(System.currentTimeMillis() - startMs, ok);
        }
    }

    /**
     * 解析表单提交的预签名请求并复用统一校验与签名流程。
     */
    public UploadPresignVO generatePresignedUrlFromForm(
            String businessType,
            String businessTypeCamel,
            String fileName,
            String fileNameCamel,
            String contentType,
            String contentTypeCamel,
            String fileSizeRaw,
            String fileSizeCamelRaw
    ) {
        Long fileSize = null;
        String effectiveSizeRaw = firstNonBlank(fileSizeRaw, fileSizeCamelRaw);
        if (!effectiveSizeRaw.isEmpty()) {
            try {
                fileSize = Long.parseLong(effectiveSizeRaw);
            } catch (NumberFormatException ex) {
                throw new BusinessException(GatewayErrorCode.INVALID_PARAMS,
                        "参数错误：请求体格式非法", "invalid_params", ex);
            }
        }
        UploadPresignReqDTO dto = UploadPresignReqDTO.builder()
                .businessType(firstNonBlank(businessType, businessTypeCamel))
                .fileName(firstNonBlank(fileName, fileNameCamel))
                .contentType(firstNonBlank(contentType, contentTypeCamel))
                .fileSize(fileSize)
                .build();
        return generatePresignedUrl(dto);
    }

    private String buildObjectKey(String prefix, String ext) {
        byte[] bytes = new byte[16];
        SECURE_RANDOM.nextBytes(bytes);
        String randomHex = HexFormat.of().formatHex(bytes);
        String date = LocalDate.now(clock).format(DATE_FMT);
        return prefix + "/" + date + "/" + randomHex + ext;
    }

    private long effectivePresignTtlSeconds() {
        if (dynamicConfig != null) {
            DynamicGatewayConfig.UploadConfig u = dynamicConfig.getUpload();
            if (u != null && u.getPresignTtlSeconds() > 0L) {
                return u.getPresignTtlSeconds();
            }
        }
        if (storageProperties != null && storageProperties.getPresignTtlSeconds() > 0L) {
            return storageProperties.getPresignTtlSeconds();
        }
        return DEFAULT_PRESIGN_TTL_SECONDS;
    }

    private long effectiveMaxFileSize() {
        if (dynamicConfig != null) {
            DynamicGatewayConfig.UploadConfig u = dynamicConfig.getUpload();
            if (u != null && u.getMaxFileSize() > 0L) {
                return u.getMaxFileSize();
            }
        }
        if (storageProperties != null && storageProperties.getMaxFileSize() > 0L) {
            return storageProperties.getMaxFileSize();
        }
        return DEFAULT_MAX_FILE_SIZE;
    }

    private List<String> effectiveAllowedContentTypes() {
        if (dynamicConfig != null) {
            DynamicGatewayConfig.UploadConfig u = dynamicConfig.getUpload();
            if (u != null && u.getAllowedContentTypes() != null && !u.getAllowedContentTypes().isEmpty()) {
                return u.getAllowedContentTypes();
            }
        }
        if (storageProperties != null && storageProperties.getAllowedContentTypes() != null
                && !storageProperties.getAllowedContentTypes().isEmpty()) {
            return storageProperties.getAllowedContentTypes();
        }
        return SupportedMediaFormat.defaultAllowedContentTypes();
    }

    private boolean isContentTypeAllowed(String contentType) {
        for (String allowed : effectiveAllowedContentTypes()) {
            if (allowed != null && allowed.trim().equalsIgnoreCase(contentType)) {
                return true;
            }
        }
        return false;
    }

    private SupportedMediaFormat resolveMediaFormat(String fileName, String rawContentType) {
        String rawExt = extractLowerExt(fileName);
        String ct = normalizeContentType(rawContentType);

        SupportedMediaFormat format;
        if (!rawExt.isEmpty()) {
            format = SupportedMediaFormat.fromExtension(rawExt);
            if (format == null) {
                return null;
            }
            if (!ct.isEmpty() && !ct.equals(format.contentType)) {
                return null;
            }
        } else if (!ct.isEmpty()) {
            format = SupportedMediaFormat.fromContentType(ct);
            if (format == null) {
                return null;
            }
        } else {
            return null;
        }

        return isContentTypeAllowed(format.contentType) ? format : null;
    }

    private static String extractLowerExt(String fileName) {
        if (fileName == null) {
            return "";
        }
        String trimmed = fileName.trim();
        int slash = Math.max(trimmed.lastIndexOf('/'), trimmed.lastIndexOf('\\'));
        String base = slash >= 0 ? trimmed.substring(slash + 1) : trimmed;
        int dot = base.lastIndexOf('.');
        if (dot < 0 || dot == base.length() - 1) {
            return "";
        }
        return base.substring(dot).toLowerCase(Locale.ROOT);
    }

    private static String normalizeContentType(String raw) {
        if (raw == null || raw.isBlank()) {
            return "";
        }
        String trimmed = raw.trim();
        int semi = trimmed.indexOf(';');
        if (semi >= 0) {
            trimmed = trimmed.substring(0, semi);
        }
        return trimmed.trim().toLowerCase(Locale.ROOT);
    }

    private static String trimToEmpty(String raw) {
        return raw != null ? raw.trim() : "";
    }

    private static String firstNonBlank(String a, String b) {
        if (a != null && !a.isBlank()) {
            return a.trim();
        }
        if (b != null && !b.isBlank()) {
            return b.trim();
        }
        return "";
    }
}
