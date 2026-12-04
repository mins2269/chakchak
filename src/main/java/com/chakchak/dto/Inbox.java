package com.chakchak.dto;

/** 알림 탭의 세 구역 */
public record Inbox(InboxSection<ConfirmItem> toConfirm, InboxSection<AlertItem> upcoming,
                    InboxSection<AlertItem> expired) {
}
