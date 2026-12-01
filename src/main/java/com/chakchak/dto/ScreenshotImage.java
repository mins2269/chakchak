package com.chakchak.dto;

import org.springframework.core.io.Resource;

public record ScreenshotImage(Resource resource, String contentType) {
}
