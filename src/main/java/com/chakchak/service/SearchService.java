package com.chakchak.service;

import com.chakchak.domain.Screenshot;
import com.chakchak.domain.Tag;
import com.chakchak.dto.ScreenshotName;
import com.chakchak.dto.SearchItem;
import com.chakchak.dto.SearchResult;
import com.chakchak.dto.TextPart;
import com.chakchak.repository.ScreenshotRepository;
import com.chakchak.repository.ScreenshotSearch;
import com.chakchak.repository.UserRepository;
import java.util.ArrayList;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 스크린샷 검색. 정리 상태와 상관없이 본인의 것을 모두 찾는다. 검색어와 추출 글자는 로그에 남기지 않는다. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class SearchService {

    public static final int MAX_RESULTS = 50;
    /** 최근에 찍은 것부터 */
    private static final Sort NEWEST = Sort.by(Sort.Direction.DESC, "takenOn", "uploadedAt", "id");

    private final ScreenshotRepository screenshotRepository;
    private final UserRepository userRepository;

    public SearchResult search(Long userId, String input) {
        SearchQuery query = SearchQuery.of(input);
        if (query.isEmpty()) {
            return SearchResult.notSearched();
        }
        boolean agreed = userRepository.findById(userId).orElseThrow().hasAgreedToAi();
        // 더 있는지 알기 위해 한 건을 더 읽는다.
        List<Screenshot> found = screenshotRepository.findBy(
                ScreenshotSearch.matching(userId, query.terms(), agreed),
                fluent -> fluent.sortBy(NEWEST).limit(MAX_RESULTS + 1).all());
        List<SearchItem> items = found.stream()
                .limit(MAX_RESULTS)
                .map(screenshot -> toItem(screenshot, query, agreed))
                .toList();
        return new SearchResult(true, items, found.size() > MAX_RESULTS, !agreed);
    }

    private SearchItem toItem(Screenshot screenshot, SearchQuery query, boolean agreed) {
        String name = ScreenshotName.of(screenshot);
        String title = screenshot.getTitle() == null ? "" : screenshot.getTitle();
        List<String> candidates = new ArrayList<>();
        if (agreed) {
            candidates.add(screenshot.getExtractedText());
        }
        candidates.add(screenshot.getMemo());
        screenshot.getTags().stream().map(Tag::getName).forEach(candidates::add);
        return new SearchItem(screenshot.getId(),
                // 제목이 없어 대신 보여주는 촬영일은 찾은 대상이 아니다.
                title.isEmpty() ? List.of(new TextPart(name, false)) : query.highlight(title),
                folderName(screenshot), query.snippet(title, candidates), screenshot.getTakenOn());
    }

    private static String folderName(Screenshot screenshot) {
        if (screenshot.getCategory() != null) {
            return screenshot.getCategory().getName();
        }
        return screenshot.isLater() ? "나중에" : "미정리";
    }
}
