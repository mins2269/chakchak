package com.chakchak.analysis;

import java.nio.file.Path;

/** 이미지에서 글자를 읽는다. 구현을 바꿔 끼울 수 있다. 외부 OCR을 쓰면 이미지 전송을 고지해야 한다. */
public interface OcrService {

    /**
     * @return 읽은 글자 원문. 읽을 글자가 없으면 빈 문자열
     * @throws OcrException 읽지 못했다. 메시지에 글자를 담지 않는다.
     */
    String extract(Path image);
}
