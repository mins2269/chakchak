package com.chakchak.dto;

/** 화면에 보여줄 글자 조각. match면 검색어와 일치한 부분이라 굵게 보여준다. */
public record TextPart(String text, boolean match) {
}
