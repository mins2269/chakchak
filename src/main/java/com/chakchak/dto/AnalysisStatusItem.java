package com.chakchak.dto;

public record AnalysisStatusItem(Long id, AnalysisProgress progress, String message, boolean retryable) {
}
