package com.chakchak.dto;

import java.util.List;

public record FolderContents(String name, List<ScreenshotItem> items) {
}
