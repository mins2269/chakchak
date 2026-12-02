package com.chakchak.service;

import com.chakchak.domain.Tag;
import com.chakchak.domain.User;
import com.chakchak.repository.TagRepository;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** 태그 이름을 사용자의 태그로 바꾼다. 없으면 만든다. 호출하는 쪽의 트랜잭션 안에서 쓴다. */
@Component
@RequiredArgsConstructor
class TagResolver {

    private final TagRepository tagRepository;

    /** @param names TagNames.parse를 거친 이름 */
    List<Tag> resolve(User user, List<String> names) {
        return names.stream()
                .map(name -> tagRepository.findByUserIdAndName(user.getId(), name)
                        .orElseGet(() -> tagRepository.saveAndFlush(Tag.create(user, name))))
                .distinct()
                .toList();
    }
}
