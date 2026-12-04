package com.chakchak.service;

import com.chakchak.domain.Screenshot;
import com.chakchak.domain.TagNames;
import com.chakchak.dto.SearchItem;
import com.chakchak.dto.SearchResult;
import com.chakchak.dto.TextPart;
import com.chakchak.repository.ScreenshotRepository;
import com.chakchak.repository.ScreenshotSearch;
import com.chakchak.repository.UserRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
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
    private final CategoryService categoryService;

    /**
     * @param input    검색어. 짧으면 쓰지 않는다.
     * @param folderId 고른 폴더. null이면 전체. 검색어 없이 폴더만 고르면 그 폴더의 것을 보여준다.
     * @throws CategoryNotFoundException 없는 폴더거나 다른 사용자의 폴더다.
     */
    public SearchResult search(Long userId, String input, Long folderId) {
        SearchQuery query = SearchQuery.of(input);
        if (folderId != null) {
            categoryService.getOwned(userId, folderId);
        } else if (query.isEmpty()) {
            return SearchResult.notSearched();
        }
        boolean agreed = userRepository.findById(userId).orElseThrow().hasAgreedToAi();
        // 더 있는지 알기 위해 한 건을 더 읽는다.
        List<Screenshot> found = screenshotRepository.findBy(
                ScreenshotSearch.matching(userId, folderId, query.terms(), agreed),
                fluent -> fluent.sortBy(NEWEST).limit(MAX_RESULTS + 1).all());
        List<SearchItem> items = found.stream()
                .limit(MAX_RESULTS)
                .map(screenshot -> toItem(screenshot, query, agreed))
                .toList();
        return new SearchResult(true, items, found.size() > MAX_RESULTS, !agreed && !query.isEmpty());
    }

    private SearchItem toItem(Screenshot screenshot, SearchQuery query, boolean agreed) {
        List<String> texts = new ArrayList<>();
        if (agreed) {
            texts.add(screenshot.getExtractedText());
        }
        texts.add(screenshot.getMemo());
        List<TextPart> snippet = query.snippet(texts);
        String tags = screenshot.getTags().stream()
                .flatMap(tag -> TagNames.split(tag.getName()).stream())
                .map(name -> "#" + name)
                .collect(Collectors.joining(" "));
        return new SearchItem(screenshot.getId(), folderName(screenshot), screenshot.getTakenOn(), snippet,
                snippet.isEmpty() ? query.highlight(tags) : List.of());
    }

    private static String folderName(Screenshot screenshot) {
        if (screenshot.getCategory() != null) {
            return screenshot.getCategory().getName();
        }
        return screenshot.isLater() ? "나중에" : "미정리";
    }
}
