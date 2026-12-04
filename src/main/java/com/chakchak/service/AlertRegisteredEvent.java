package com.chakchak.service;

import java.util.List;

/** 만료일을 등록했거나, 확인한 만료일이 있는 항목이 알림 대상이 됐다. 커밋한 뒤에 바로 보낼 것이 있는지 본다. */
public record AlertRegisteredEvent(List<Long> screenshotIds) {
}
