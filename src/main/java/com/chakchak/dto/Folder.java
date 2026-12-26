package com.chakchak.dto;

public record Folder(Long categoryId, String name, long count, boolean alertEnabled, String icon) {
}
