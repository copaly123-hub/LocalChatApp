package com.localchat.app.util;

import com.localchat.app.model.ChatMessage;

import java.util.List;

/**
 * 按不同 chat template 把消息列表拼成模型 prompt。
 * 常见模板：ChatML、Llama2、Alpaca；none 则只做简单拼接。
 */
public class PromptBuilder {

    public static String build(String template, String systemPrompt, List<ChatMessage> msgs) {
        if (template == null) template = "chatml";
        switch (template.toLowerCase()) {
            case "chatml":
                return chatml(systemPrompt, msgs);
            case "llama2":
                return llama2(systemPrompt, msgs);
            case "alpaca":
                return alpaca(systemPrompt, msgs);
            default:
                return plain(systemPrompt, msgs);
        }
    }

    private static String chatml(String sys, List<ChatMessage> msgs) {
        StringBuilder sb = new StringBuilder();
        if (sys != null && !sys.isEmpty()) {
            sb.append("<|im_start|>system\n").append(sys).append("<|im_end|>\n");
        }
        for (ChatMessage m : msgs) {
            if (m.role == ChatMessage.ROLE_SYSTEM) continue;
            String role = m.isUser() ? "user" : "assistant";
            sb.append("<|im_start|>").append(role).append("\n")
                    .append(m.content == null ? "" : m.content.trim())
                    .append("<|im_end|>\n");
        }
        sb.append("<|im_start|>assistant\n");
        return sb.toString();
    }

    private static String llama2(String sys, List<ChatMessage> msgs) {
        StringBuilder sb = new StringBuilder();
        sb.append("<s>");
        if (sys != null && !sys.isEmpty()) {
            sb.append("[INST] <<SYS>>\n").append(sys).append("\n<</SYS>>\n\n");
        } else {
            sb.append("[INST] ");
        }
        boolean first = true;
        for (ChatMessage m : msgs) {
            if (m.role == ChatMessage.ROLE_SYSTEM) continue;
            if (m.isUser()) {
                if (!first) sb.append("[INST] ");
                sb.append(m.content == null ? "" : m.content.trim()).append(" [/INST] ");
                first = false;
            } else {
                sb.append(m.content == null ? "" : m.content.trim()).append(" </s><s> ");
            }
        }
        return sb.toString();
    }

    private static String alpaca(String sys, List<ChatMessage> msgs) {
        StringBuilder sb = new StringBuilder();
        if (sys != null && !sys.isEmpty()) sb.append(sys).append("\n\n");
        for (ChatMessage m : msgs) {
            if (m.role == ChatMessage.ROLE_SYSTEM) continue;
            if (m.isUser()) {
                sb.append("### Instruction:\n").append(m.content == null ? "" : m.content.trim()).append("\n\n");
            } else {
                sb.append("### Response:\n").append(m.content == null ? "" : m.content.trim()).append("\n\n");
            }
        }
        sb.append("### Response:\n");
        return sb.toString();
    }

    private static String plain(String sys, List<ChatMessage> msgs) {
        StringBuilder sb = new StringBuilder();
        if (sys != null && !sys.isEmpty()) sb.append(sys).append("\n\n");
        for (ChatMessage m : msgs) {
            if (m.role == ChatMessage.ROLE_SYSTEM) continue;
            String who = m.isUser() ? "用户" : "助手";
            sb.append(who).append("：").append(m.content == null ? "" : m.content.trim()).append("\n");
        }
        sb.append("助手：");
        return sb.toString();
    }
}
