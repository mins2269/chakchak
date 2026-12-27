package com.chakchak.service;

import com.chakchak.domain.Draft;
import com.chakchak.domain.ExpiryChoice;
import com.chakchak.domain.ExpiryStatus;
import com.chakchak.domain.Screenshot;
import com.chakchak.domain.ScreenshotStatus;
import com.chakchak.dto.DoneItem;
import com.chakchak.dto.DoneResult;
import com.chakchak.dto.Folder;
import com.chakchak.dto.HomeView;
import com.chakchak.dto.OrganizeItem;
import com.chakchak.dto.PhotoTile;
import com.chakchak.repository.DraftRepository;
import com.chakchak.repository.ScreenshotRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/** 홈, 미정리, 직접 정리 화면의 조회. 모두 본인의 것만 읽는다. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class LibraryService {

    private static final int HOME_CARDS = 3;
    private static final int PANEL_FOLDERS = 4;
    private static final int PANEL_PHOTOS = 6;

    /** 한 번에 넘겨 볼 수 있는 장수 */
    public static final int MAX_ITEMS = 50;

    private final ScreenshotRepository screenshotRepository;
    private final DraftRepository draftRepository;
    private final ScreenshotService screenshotService;
    private final ArchiveService archiveService;

    public HomeView home(Long userId) {
        List<Screenshot> unsorted = screenshotService.findUnorganized(userId, false);
        Map<Long, Folder> folders = archiveService.folders(userId).folders().stream()
                .collect(Collectors.toMap(Folder::categoryId, Function.identity()));
        List<Folder> recentFolders = screenshotRepository.findFolderActivities(userId).stream()
                .limit(PANEL_FOLDERS)
                .map(activity -> folders.get(activity.categoryId()))
                .toList();
        List<Long> recent = screenshotRepository
                .findAllByUserIdAndStatusInOrderByUploadedAtAscIdAsc(userId, List.of(ScreenshotStatus.ORGANIZED))
                .stream()
                .sorted(Comparator.comparing(LibraryService::organizedAt)
                        .thenComparing(Screenshot::getId).reversed())
                .limit(PANEL_PHOTOS)
                .map(Screenshot::getId)
                .toList();
        LocalDate today = LocalDate.now(Screenshot.ZONE);
        List<Long> expiring = screenshotRepository.findAlertListed(userId).stream()
                .filter(screenshot -> screenshot.isAlertTarget(today))
                .sorted(Comparator.comparing(Screenshot::getExpiryDate))
                .limit(PANEL_PHOTOS)
                .map(Screenshot::getId)
                .toList();
        // 최근에 올린 것부터 보여준다.
        List<Long> cards = unsorted.reversed().stream().limit(HOME_CARDS).map(Screenshot::getId).toList();
        return new HomeView(unsorted.size(), cards, recentFolders, recent, expiring);
    }

    /** 오래 전에 올린 것부터 */
    public List<PhotoTile> unsorted(Long userId) {
        LocalDate today = LocalDate.now(Screenshot.ZONE);
        return screenshotService.findUnorganized(userId, false).stream()
                .map(screenshot -> new PhotoTile(screenshot.getId(), screenshot.getTakenOn(),
                        screenshot.getStatus() == ScreenshotStatus.ANALYZING, screenshot.hasPendingExpiry(today)))
                .toList();
    }

    /**
     * 정리 화면에 넘겨 볼 사진. 분석 중인 것은 빼고 오래된 순으로 {@link SortService#MAX_ITEMS}장까지 담는다.
     * AI가 읽은 만료일은 채우지 않는다. '완료'를 누르는 것만으로 알림에 등록되지 않게 한다.
     *
     * @param picked 고른 사진. 비어 있으면 미정리 전체
     */
    public List<OrganizeItem> toOrganize(Long userId, Collection<Long> picked) {
        List<Screenshot> targets = screenshotService.findUnorganized(userId, false).stream()
                .filter(Screenshot::isSortable)
                .filter(screenshot -> picked.isEmpty() || picked.contains(screenshot.getId()))
                .limit(MAX_ITEMS)
                .toList();
        Map<Long, Draft> drafts = draftRepository
                .findAllByScreenshotIdIn(targets.stream().map(Screenshot::getId).toList())
                .stream()
                .collect(Collectors.toMap(Draft::getScreenshotId, Function.identity()));
        LocalDate today = LocalDate.now(Screenshot.ZONE);
        return targets.stream()
                .map(screenshot -> toItem(screenshot, drafts.get(screenshot.getId()), today))
                .toList();
    }

    public DoneResult done(Long userId, List<Long> ids) {
        Map<Long, Screenshot> mine = screenshotRepository.findAllByUserIdAndIdIn(userId, ids).stream()
                .collect(Collectors.toMap(Screenshot::getId, Function.identity()));
        List<DoneItem> items = ids.stream().distinct()
                .map(mine::get)
                .filter(screenshot -> screenshot != null && screenshot.getStatus() == ScreenshotStatus.ORGANIZED)
                .map(screenshot -> new DoneItem(screenshot.getId(), screenshot.getTitle(),
                        screenshot.getCategory().getName()))
                .toList();
        return new DoneResult(items, mine.size() - items.size());
    }

    private static Instant organizedAt(Screenshot screenshot) {
        return screenshot.getOrganizedAt() != null ? screenshot.getOrganizedAt() : screenshot.getUploadedAt();
    }

    private static OrganizeItem toItem(Screenshot screenshot, Draft draft, LocalDate today) {
        LocalDate expiry = screenshot.getExpiryStatus() == ExpiryStatus.CONFIRMED ? screenshot.getExpiryDate() : null;
        Long categoryId = null;
        String title = screenshot.getTitle();
        String memo = screenshot.getMemo();
        // 예전 '사용자 모드'의 임시 저장이 있으면 그 입력을 이어 쓴다.
        if (draft != null) {
            categoryId = draft.getCategory() == null ? null : draft.getCategory().getId();
            title = draft.getTitle() != null ? draft.getTitle() : title;
            memo = draft.getMemo() != null ? draft.getMemo() : memo;
            expiry = draft.getExpiryChoice() == ExpiryChoice.REGISTER ? draft.getExpiryDate() : expiry;
        }
        return new OrganizeItem(screenshot.getId(), screenshot.getTakenOn(), categoryId,
                title == null ? "" : title, memo == null ? "" : memo, expiry, screenshot.hasPendingExpiry(today));
    }
}
