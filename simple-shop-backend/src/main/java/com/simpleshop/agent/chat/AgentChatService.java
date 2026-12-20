package com.simpleshop.agent.chat;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;

import com.simpleshop.agent.api.AgentException;
import com.simpleshop.common.text.TextRules;
import com.simpleshop.common.web.RequestIdFilter;

/**
 * v2.1.0 商家智能体：校验协议体后转交 Node 服务，Spring 不组装提示词、不调用模型。
 *
 * <p>只放行商品规格、定制与售后答疑所需的单轮问答上下文；历史仅允许 user / assistant，禁止平台用
 * system 历史跨过商家侧系统提示词。Node 返回的 products 只接受字符串 id，进一步语义校验在 Node
 * 的工具结果收集处完成；这里保持协议边界的类型安全与稳定错误形状。
 */
@Service
public class AgentChatService {

    private static final Logger log = LoggerFactory.getLogger(AgentChatService.class);

    static final int MAX_SESSION_ID = 100;
    static final int MAX_QUESTION = 2_000;
    static final int MAX_PRODUCT_ID = 50;
    static final int MAX_HISTORY = 20;
    static final int MAX_HISTORY_CONTENT = 2_000;

    private final AgentChatClient client;

    public AgentChatService(AgentChatClient client) {
        this.client = client;
    }

    public AgentChatResponse chat(AgentChatRequest request) {
        validate(request);
        String requestId = MDC.get(RequestIdFilter.MDC_KEY);
        try {
            AgentChatResponse response = client.chat(requestId, request);
            if (response == null || TextRules.trimToNull(response.answer()) == null) {
                throw new IllegalStateException("merchant agent returned an empty answer");
            }
            return response;
        } catch (RuntimeException error) {
            // 错误正文只进服务端日志；协议只给固定的 INTERNAL_ERROR。
            log.error("merchant agent call failed: requestId={} sessionId={}",
                    requestId, request.sessionId(), error);
            throw new IllegalStateException("merchant agent call failed", error);
        }
    }

    private static void validate(AgentChatRequest request) {
        if (request == null) {
            throw AgentException.invalidParams("request body is required", "body");
        }
        String sessionId = TextRules.trimToNull(request.sessionId());
        if (sessionId == null) {
            throw AgentException.invalidParams("session_id is required", "$.session_id");
        }
        if (TextRules.charCount(sessionId) > MAX_SESSION_ID) {
            throw AgentException.invalidParams(
                    "session_id must be at most " + MAX_SESSION_ID + " characters", "$.session_id");
        }
        String question = TextRules.trimToNull(request.question());
        if (question == null) {
            throw AgentException.invalidParams("question is required", "$.question");
        }
        if (TextRules.charCount(question) > MAX_QUESTION) {
            throw AgentException.invalidParams(
                    "question must be at most " + MAX_QUESTION + " characters", "$.question");
        }
        if (request.context() == null) {
            return;
        }
        String productId = TextRules.trimToNull(request.context().productId());
        if (productId != null && TextRules.charCount(productId) > MAX_PRODUCT_ID) {
            throw AgentException.invalidParams(
                    "product_id must be at most " + MAX_PRODUCT_ID + " characters", "$.context.product_id");
        }
        List<AgentChatHistoryMessage> history = request.context().history();
        if (history == null) {
            return;
        }
        if (history.size() > MAX_HISTORY) {
            throw AgentException.invalidParams(
                    "history must contain at most " + MAX_HISTORY + " messages", "$.context.history");
        }
        for (int index = 0; index < history.size(); index++) {
            AgentChatHistoryMessage message = history.get(index);
            String path = "$.context.history[" + index + "]";
            if (message == null) {
                throw AgentException.invalidParams("history message is required", path);
            }
            String role = message.role();
            if (!"user".equals(role) && !"assistant".equals(role)) {
                throw AgentException.invalidParams(
                        "history role must be user or assistant", path + ".role");
            }
            String content = TextRules.trimToNull(message.content());
            if (content == null) {
                throw AgentException.invalidParams("history content is required", path + ".content");
            }
            if (TextRules.charCount(content) > MAX_HISTORY_CONTENT) {
                throw AgentException.invalidParams(
                        "history content is too long", path + ".content");
            }
        }
    }
}
