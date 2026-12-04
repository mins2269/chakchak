package com.chakchak.repository;

import com.chakchak.domain.Category;
import com.chakchak.domain.Screenshot;
import com.chakchak.domain.Tag;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.springframework.data.jpa.domain.Specification;

/** 스크린샷 검색 조건: 본인의 것 중에서 모든 단어가 폴더 이름, 제목, 태그, 메모(, 추출 글자) 어딘가에 있는 것. LIKE로 찾는다. */
public final class ScreenshotSearch {

    private static final char ESCAPE = '!';

    private ScreenshotSearch() {
    }

    /**
     * @param folderId    이 폴더 안에서만 찾는다. null이면 전체. 소유자 확인은 서비스가 한다.
     * @param terms       비어 있으면 단어 조건이 없다.
     * @param includeText 추출 글자도 찾을지
     */
    public static Specification<Screenshot> matching(Long userId, Long folderId, List<String> terms,
                                                     boolean includeText) {
        return (screenshot, query, cb) -> {
            List<Predicate> all = new ArrayList<>();
            all.add(cb.equal(screenshot.get("user").get("id"), userId));
            if (folderId != null) {
                all.add(cb.equal(screenshot.get("category").get("id"), folderId));
            }
            Join<Screenshot, Category> folder = terms.isEmpty() ? null : screenshot.join("category", JoinType.LEFT);
            for (String term : terms) {
                String pattern = "%" + escape(term.toLowerCase(Locale.ROOT)) + "%";
                List<Predicate> any = new ArrayList<>();
                any.add(cb.like(cb.lower(folder.get("name")), pattern, ESCAPE));
                any.add(cb.like(cb.lower(screenshot.get("title")), pattern, ESCAPE));
                any.add(cb.like(cb.lower(screenshot.get("memo")), pattern, ESCAPE));
                if (includeText) {
                    any.add(cb.like(cb.lower(screenshot.get("extractedText")), pattern, ESCAPE));
                }
                Subquery<Integer> tagged = query.subquery(Integer.class);
                Root<Screenshot> self = tagged.correlate(screenshot);
                Join<Screenshot, Tag> tag = self.join("tags");
                tagged.select(cb.literal(1)).where(cb.like(cb.lower(tag.get("name")), pattern, ESCAPE));
                any.add(cb.exists(tagged));
                all.add(cb.or(any.toArray(Predicate[]::new)));
            }
            return cb.and(all.toArray(Predicate[]::new));
        };
    }

    /** LIKE의 특수문자를 일반 글자로 찾게 한다. */
    static String escape(String term) {
        return term.replace("!", "!!").replace("%", "!%").replace("_", "!_");
    }
}
