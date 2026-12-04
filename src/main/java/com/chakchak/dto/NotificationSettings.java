package com.chakchak.dto;

import java.util.List;

public record NotificationSettings(int notifyDays, List<AlertFolder> folders, PushPage push) {
}
