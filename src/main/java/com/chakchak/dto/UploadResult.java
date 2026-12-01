package com.chakchak.dto;

import java.util.List;

public record UploadResult(int saved, int duplicated, int failed, List<String> failures) {
}
