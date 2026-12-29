package com.localchat.app.model;

public class ChatMessage {
    public static final int ROLE_USER = 0;
    public static final int ROLE_ASSISTANT = 1;
    public static final int ROLE_SYSTEM = 2;

    public int role;
    public String content;
    public long time = System.currentTimeMillis();

    public ChatMessage() {
    }

    public ChatMessage(int role, String content) {
        this.role = role;
        this.content = content;
    }

    public boolean isUser() {
        return role == ROLE_USER;
    }
}
