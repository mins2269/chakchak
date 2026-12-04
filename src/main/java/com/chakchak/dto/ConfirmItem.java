package com.chakchak.dto;

import java.time.LocalDate;

/** 확인 필요 한 줄. aiDate는 AI가 읽은 만료일의 표시. 없으면 null */
public record ConfirmItem(Long id, String folder, LocalDate takenOn, String aiDate) {
}
