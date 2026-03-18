package com.echofeed.collector.manager;

import io.github.kuebyte.base.security.context.UserContext;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;

/**
 * 埋点事件身份防伪造清洗与场景解析管理器。
 */
@Component
public class EventIdentitySanitizer {

    private static final String[] TOP_LEVEL_USER_ID_ALIASES = {"uid", "userId", "login_id"};
    private static final String[] TOP_LEVEL_GUEST_STRIP_FIELDS = {"user_id", "uid", "userId", "login_id"};
    private static final String[] PROPERTY_USER_ID_ALIASES = {"uid", "user_id", "userId", "login_id"};

    /**
     * 按当前请求的已认证用户上下文清洗单条埋点事件：
     * <ul>
     *     <li>已登录用户：强制写入顶层 {@code user_id} 并覆写已存在的兼容别名字段（{@code uid}/{@code userId}/{@code login_id} 与 {@code properties.*}），防伪造他人 ID；</li>
     *     <li>游客（未登录或降级匿名）：移除一切可被下游识别为用户 ID 的伪造字段（含纯正整数形式的 {@code distinct_id}），完整保留 {@code device_id} 与非数字 {@code distinct_id}。</li>
     * </ul>
     */
    public JsonNode sanitize(JsonNode data, UserContext userContext) {
        if (!(data instanceof ObjectNode obj)) {
            return data;
        }
        ObjectNode props = (obj.get("properties") instanceof ObjectNode propsObj) ? propsObj : null;

        if (isAuthenticatedUser(userContext)) {
            String uid = Long.toString(userContext.getUserId());
            obj.put("user_id", uid);
            for (String alias : TOP_LEVEL_USER_ID_ALIASES) {
                if (obj.has(alias)) {
                    obj.put(alias, uid);
                }
            }
            if (props != null) {
                for (String alias : PROPERTY_USER_ID_ALIASES) {
                    if (props.has(alias)) {
                        props.put(alias, uid);
                    }
                }
            }
            return obj;
        }

        // 游客态：移除一切可能伪造用户身份的顶层与属性字段
        for (String field : TOP_LEVEL_GUEST_STRIP_FIELDS) {
            obj.remove(field);
        }
        // 下游内容池会将正整数形式的 distinct_id 回退解析为 user_id，游客态必须拦截纯数字伪造值
        if (obj.has("distinct_id") && isPositiveIntegerNode(obj.get("distinct_id"))) {
            obj.remove("distinct_id");
        }
        if (props != null) {
            for (String field : PROPERTY_USER_ID_ALIASES) {
                props.remove(field);
            }
        }
        return obj;
    }

    /**
     * 统一解析事件归属场景，优先读取顶层 {@code scene}，缺省回退 {@code properties.scene}。
     */
    public String resolveScene(JsonNode data) {
        if (!(data instanceof ObjectNode obj)) {
            return "";
        }
        JsonNode topScene = obj.get("scene");
        if (topScene != null && topScene.isTextual()) {
            String trimmed = topScene.asText().trim();
            if (!trimmed.isEmpty()) {
                return trimmed;
            }
        }
        JsonNode propsNode = obj.get("properties");
        if (propsNode != null && propsNode.isObject()) {
            JsonNode propScene = propsNode.get("scene");
            if (propScene != null && propScene.isTextual()) {
                return propScene.asText().trim();
            }
        }
        return "";
    }

    /**
     * 判断当前上下文是否表示已认证且携带正整数用户 ID 的合法用户。
     */
    public static boolean isAuthenticatedUser(UserContext userContext) {
        return userContext != null
                && userContext.isAuthenticated()
                && userContext.getUserId() != null
                && userContext.getUserId() > 0L;
    }

    /**
     * 判断任意 JSON 节点是否为正整数（兼容字符串、64 位整型及无小数部分的浮点/十进制数值）。
     */
    static boolean isPositiveIntegerNode(JsonNode node) {
        if (node == null || node.isNull() || node.isMissingNode()) {
            return false;
        }
        if (node.isTextual()) {
            String trimmed = node.asText().trim();
            if (trimmed.isEmpty()) {
                return false;
            }
            try {
                return Long.parseLong(trimmed) > 0L;
            } catch (NumberFormatException ex) {
                return false;
            }
        }
        if (node.isIntegralNumber()) {
            return node.canConvertToLong() && node.longValue() > 0L;
        }
        if (node.isNumber()) {
            try {
                BigDecimal bd = node.decimalValue();
                if (bd.signum() <= 0) {
                    return false;
                }
                BigDecimal stripped = bd.stripTrailingZeros();
                return stripped.scale() <= 0 && stripped.longValueExact() > 0L;
            } catch (ArithmeticException ex) {
                return false;
            }
        }
        return false;
    }
}
