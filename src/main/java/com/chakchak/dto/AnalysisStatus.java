package com.chakchak.dto;

import java.util.List;

public record AnalysisStatus(List<AnalysisStatusItem> items, int analyzing, int reviewReady, int failed) {
}
