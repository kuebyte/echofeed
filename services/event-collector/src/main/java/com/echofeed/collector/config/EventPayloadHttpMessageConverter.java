package com.echofeed.collector.config;

import com.echofeed.collector.dto.BatchEventReportDTO;
import com.echofeed.collector.dto.SingleEventReportDTO;
import com.echofeed.collector.enums.CollectorErrorCode;
import com.echofeed.collector.interceptor.RequestBodySizeLimitFilter;
import io.github.kuebyte.base.core.exception.BusinessException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpInputMessage;
import org.springframework.http.HttpOutputMessage;
import org.springframework.http.MediaType;
import org.springframework.http.converter.AbstractHttpMessageConverter;
import org.springframework.http.converter.HttpMessageNotReadableException;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 埋点上报专用单次流反序列化 {@link org.springframework.http.converter.HttpMessageConverter}：
 * <ul>
 *     <li>同时兼容 {@code application/json}、{@code application/*+json}、浏览器 {@code navigator.sendBeacon} 的 {@code text/plain}
 *         以及未显式声明 Content-Type 时的 {@code application/octet-stream}；</li>
 *     <li>基于 Spring 容器托管 {@link ObjectMapper} 派生严格配置副本（开启 {@code USE_BIG_DECIMAL_FOR_FLOATS}
 *         与 {@code FAIL_ON_TRAILING_TOKENS}），直接从输入流单次解析为 {@link SingleEventReportDTO} 或 {@link BatchEventReportDTO}，
 *         完整保留 64 位整数精度并彻底消除同一请求反序列化两次的性能损耗；</li>
 *     <li>仅负责埋点请求入参反序列化（{@code canWrite} 返回 {@code false}），不影响其余控制器与 OpenAPI 文档序列化。</li>
 * </ul>
 */
public class EventPayloadHttpMessageConverter extends AbstractHttpMessageConverter<Object> {

    private static final List<String> BATCH_WRAPPER_FIELDS = List.of("events", "data");

    private final ObjectMapper strictMapper;

    public EventPayloadHttpMessageConverter(ObjectMapper baseMapper) {
        super(
                StandardCharsets.UTF_8,
                MediaType.APPLICATION_JSON,
                new MediaType("application", "*+json"),
                MediaType.TEXT_PLAIN,
                MediaType.APPLICATION_OCTET_STREAM
        );
        ObjectMapper copy = (baseMapper != null) ? baseMapper.copy() : new ObjectMapper();
        copy.enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);
        copy.enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
        this.strictMapper = copy;
    }

    @Override
    protected boolean supports(Class<?> clazz) {
        return SingleEventReportDTO.class.equals(clazz) || BatchEventReportDTO.class.equals(clazz);
    }

    @Override
    public boolean canWrite(Class<?> clazz, MediaType mediaType) {
        return false;
    }

    @Override
    protected Object readInternal(Class<?> clazz, HttpInputMessage inputMessage) throws IOException {
        JsonNode root = parseStrictFromStream(inputMessage);
        if (SingleEventReportDTO.class.equals(clazz)) {
            return SingleEventReportDTO.of(root);
        }
        if (BatchEventReportDTO.class.equals(clazz)) {
            return buildBatchDto(root);
        }
        throw new HttpMessageNotReadableException("不支持的埋点请求目标类型: " + clazz.getName(), inputMessage);
    }

    @Override
    protected void writeInternal(Object o, HttpOutputMessage outputMessage) {
        throw new UnsupportedOperationException("EventPayloadHttpMessageConverter 仅用于埋点请求反序列化");
    }

    /**
     * 暴露严格配置副本的批量解码辅助方法（供单元测试独立验证混合批量载荷解析规则）。
     */
    public BatchEventReportDTO decodeBatch(byte[] rawBody) {
        if (rawBody == null || rawBody.length == 0) {
            throw new BusinessException(CollectorErrorCode.ERR_REQUEST);
        }
        try {
            JsonNode root = strictMapper.readTree(rawBody);
            if (root == null || root.isMissingNode()) {
                throw new BusinessException(CollectorErrorCode.ERR_REQUEST);
            }
            return buildBatchDto(root);
        } catch (BusinessException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new BusinessException(CollectorErrorCode.ERR_REQUEST, null, null, ex);
        }
    }

    /**
     * 暴露严格配置副本的单条解码辅助方法（供单元测试独立验证 64 位整数与单条事件解析）。
     */
    public SingleEventReportDTO decodeSingle(byte[] rawBody) {
        if (rawBody == null || rawBody.length == 0) {
            throw new BusinessException(CollectorErrorCode.ERR_REQUEST);
        }
        try {
            JsonNode root = strictMapper.readTree(rawBody);
            if (root == null || root.isMissingNode()) {
                throw new BusinessException(CollectorErrorCode.ERR_REQUEST);
            }
            return SingleEventReportDTO.of(root);
        } catch (BusinessException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new BusinessException(CollectorErrorCode.ERR_REQUEST, null, null, ex);
        }
    }

    private JsonNode parseStrictFromStream(HttpInputMessage inputMessage) throws IOException {
        MediaType contentType = inputMessage.getHeaders().getContentType();
        Charset charset = (contentType != null) ? contentType.getCharset() : null;
        InputStream body = inputMessage.getBody();

        try {
            JsonNode root = (charset != null && !StandardCharsets.UTF_8.equals(charset))
                    ? strictMapper.readTree(new InputStreamReader(body, charset))
                    : strictMapper.readTree(body);
            if (root == null || root.isMissingNode()) {
                throw new HttpMessageNotReadableException("埋点请求体不能为空", inputMessage);
            }
            return root;
        } catch (BusinessException ex) {
            throw ex;
        } catch (JsonProcessingException ex) {
            if (RequestBodySizeLimitFilter.isPayloadTooLargeCause(ex)) {
                throw new BusinessException(CollectorErrorCode.ERR_PAYLOAD_TOO_LARGE);
            }
            throw new HttpMessageNotReadableException("埋点事件 JSON 语法错误", ex, inputMessage);
        } catch (IOException ex) {
            if (RequestBodySizeLimitFilter.isPayloadTooLargeCause(ex)) {
                throw new BusinessException(CollectorErrorCode.ERR_PAYLOAD_TOO_LARGE);
            }
            throw ex;
        }
    }

    private static BatchEventReportDTO buildBatchDto(JsonNode root) {
        if (root.isNull()) {
            return BatchEventReportDTO.valid(Collections.emptyList());
        }
        if (root.isArray()) {
            return BatchEventReportDTO.valid(extractArrayItems(root));
        }
        if (root.isObject()) {
            for (String field : BATCH_WRAPPER_FIELDS) {
                if (!root.has(field)) {
                    continue;
                }
                JsonNode listNode = root.get(field);
                if (listNode == null || listNode.isNull()) {
                    return BatchEventReportDTO.valid(Collections.emptyList());
                }
                if (!listNode.isArray()) {
                    return BatchEventReportDTO.invalid("批量埋点字段 " + field + " 必须为数组");
                }
                return BatchEventReportDTO.valid(extractArrayItems(listNode));
            }
            return BatchEventReportDTO.invalid("批量埋点对象必须包含 events 或 data 字段");
        }
        return BatchEventReportDTO.invalid("批量埋点请求体必须为 JSON 数组、包裹对象或 null");
    }

    private static List<JsonNode> extractArrayItems(JsonNode arrayNode) {
        List<JsonNode> items = new ArrayList<>(arrayNode.size());
        for (JsonNode element : arrayNode) {
            items.add(element);
        }
        return items;
    }
}
