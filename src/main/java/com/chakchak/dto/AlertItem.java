package com.chakchak.dto;

/** 다가오는 알림과 만료된 항목 한 줄. dday는 다가오는 알림에만 있다. */
public record AlertItem(Long id, String name, String dday, String date) {
}
