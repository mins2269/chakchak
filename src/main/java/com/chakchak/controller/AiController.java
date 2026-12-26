package com.chakchak.controller;

import com.chakchak.domain.DraftAction;
import com.chakchak.domain.ExpiryChoice;
import com.chakchak.domain.InvalidDraftException;
import com.chakchak.dto.AnalysisRequestResult;
import com.chakchak.dto.AnalysisStatus;
import com.chakchak.dto.AnalysisPlan;
import com.chakchak.dto.ApplySummary;
import com.chakchak.dto.ReviewDecision;
import com.chakchak.dto.ReviewItem;
import com.chakchak.dto.ReviewSession;
import com.chakchak.security.LoginUser;
import com.chakchak.service.AiConsentRequiredException;
import com.chakchak.service.AiReviewService;
import com.chakchak.service.AnalysisRequestException;
import com.chakchak.service.AnalysisRequestService;
import com.chakchak.service.AnalysisStatusService;
import com.chakchak.service.CategoryRequiredException;
import com.chakchak.service.CategoryService;
import com.chakchak.service.ResultChangedException;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.http.HttpStatus;
import org.springframework.ui.Model;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** AI 모드: 대상 선택과 분석 요청 */
@Controller
@RequiredArgsConstructor
public class AiController {

    private final AnalysisRequestService analysisRequestService;
    private final AnalysisStatusService analysisStatusService;
    private final AiReviewService aiReviewService;
    private final CategoryService categoryService;

    @GetMapping("/ai")
    public String select(@AuthenticationPrincipal LoginUser loginUser,
                         @RequestParam(defaultValue = "false") boolean later, Model model) {
        model.addAttribute("later", later);
        model.addAttribute("select", analysisRequestService.open(loginUser.getId(), later));
        return "ai-select";
    }

    /** 미정리에서 '퍼키에게 맡기기'를 눌렀을 때 지금 분석할 수 있는 사진 */
    @GetMapping("/ai/plan")
    @ResponseBody
    public AnalysisPlan plan(@AuthenticationPrincipal LoginUser loginUser,
                             @RequestParam(value = "pick", defaultValue = "") List<Long> picked) {
        return analysisRequestService.plan(loginUser.getId(), picked);
    }

    /**
     * @param items 선택한 스크린샷 id
     * @param agree 동의 화면에서 '동의하고 분석'을 눌렀는지
     */
    @PostMapping("/ai/request")
    public String request(@AuthenticationPrincipal LoginUser loginUser,
                          @RequestParam(defaultValue = "false") boolean later,
                          @RequestParam(value = "item", defaultValue = "") List<Long> items,
                          @RequestParam(defaultValue = "false") boolean agree,
                          Model model, RedirectAttributes redirectAttributes) {
        try {
            AnalysisRequestResult result = analysisRequestService.request(loginUser.getId(), items, agree);
            redirectAttributes.addFlashAttribute("message", "분석을 요청했어요. 새로 분석 %d장, 바로 확인할 수 있는 기존 제안 %d장"
                    .formatted(result.tasks().size(), result.reviewReady()));
            // 같은 항목을 상태 화면에서 이어서 본다. id는 숫자라서 그대로 붙여도 안전하다.
            return "redirect:/ai/status?" + items.stream().map(id -> "item=" + id).collect(Collectors.joining("&"));
        } catch (AiConsentRequiredException e) {
            // 동의 화면을 거쳐 같은 선택으로 다시 요청한다.
            model.addAttribute("later", later);
            model.addAttribute("items", items);
            return "ai-consent";
        } catch (AnalysisRequestException e) {
            redirectAttributes.addFlashAttribute("error", e.getMessage());
            redirectAttributes.addAttribute("later", later);
            return "redirect:/ai";
        }
    }

    /** 요청한 항목의 분석 진행 상태 화면 */
    @GetMapping("/ai/status")
    public String status(@AuthenticationPrincipal LoginUser loginUser,
                         @RequestParam(value = "item", defaultValue = "") List<Long> items, Model model) {
        model.addAttribute("items", items);
        model.addAttribute("status", analysisStatusService.status(loginUser.getId(), items));
        return "ai-status";
    }

    /** 진행 상태 화면이 주기적으로 읽는다. */
    @GetMapping("/ai/status.json")
    @ResponseBody
    public AnalysisStatus statusJson(@AuthenticationPrincipal LoginUser loginUser,
                                     @RequestParam(value = "item", defaultValue = "") List<Long> items) {
        return analysisStatusService.status(loginUser.getId(), items);
    }

    /** 분석을 마친(검토 대기) 항목의 최종 확인 화면 */
    @GetMapping("/ai/review")
    public String review(@AuthenticationPrincipal LoginUser loginUser, Model model) {
        showReview(loginUser, aiReviewService.open(loginUser.getId()), model);
        return "ai-review";
    }

    /**
     * '정리 적용'. 항목마다 결정과 입력값을 받는다.
     *
     * @param params item=스크린샷id_제안버전, 그리고 항목마다 action-id, category-id, title-id, tags-id, memo-id,
     *               expiry-choice-id, expiry-date-id
     */
    @PostMapping("/ai/review/apply")
    public String applyReview(@AuthenticationPrincipal LoginUser loginUser,
                              @RequestParam MultiValueMap<String, String> params,
                              Model model, RedirectAttributes redirectAttributes) {
        List<ReviewDecision> decisions = params.getOrDefault("item", List.of()).stream()
                .map(value -> toDecision(value, params)).toList();
        try {
            ApplySummary summary = aiReviewService.apply(loginUser.getId(), decisions);
            redirectAttributes.addFlashAttribute("message", "정리 %d장, 나중에 %d장, 삭제 %d장을 적용했습니다."
                    .formatted(summary.organized(), summary.later(), summary.deleted())
                    + (summary.deleted() > 0 ? " 사진의 원본은 남아 있어요." : ""));
            return "redirect:/";
        } catch (ResultChangedException e) {
            redirectAttributes.addFlashAttribute("error", "이미 적용했거나 분석 결과가 바뀌었습니다. 다시 확인해 주세요.");
            return "redirect:/ai/review";
        } catch (CategoryRequiredException e) {
            return reshow(loginUser, decisions, "폴더를 골라 주세요. 정리하지 않을 항목은 '나중에'나 '삭제'를 고를 수 있어요.", model);
        } catch (InvalidDraftException e) {
            return reshow(loginUser, decisions, e.getMessage(), model);
        }
    }

    /** 입력한 값을 그대로 둔 채 오류를 알려준다. */
    private String reshow(LoginUser loginUser, List<ReviewDecision> decisions, String error, Model model) {
        Map<Long, ReviewDecision> byId = new java.util.HashMap<>();
        decisions.forEach(decision -> byId.put(decision.screenshotId(), decision));
        ReviewSession session = aiReviewService.open(loginUser.getId());
        List<ReviewItem> items = session.items().stream()
                .map(item -> byId.containsKey(item.id())
                        ? item.withInput(byId.get(item.id()).action(), byId.get(item.id()).categoryId(),
                        nullToEmpty(byId.get(item.id()).tags()),
                        nullToEmpty(byId.get(item.id()).memo()), byId.get(item.id()).expiryChoice(),
                        byId.get(item.id()).expiryDate())
                        : item)
                .toList();
        model.addAttribute("error", error);
        showReview(loginUser, new ReviewSession(items, session.pendingCount()), model);
        return "ai-review";
    }

    private void showReview(LoginUser loginUser, ReviewSession session, Model model) {
        // 타임리프의 session은 HTTP 세션을 가리키므로 다른 이름을 쓴다.
        model.addAttribute("review", session);
        model.addAttribute("categories", categoryService.findMine(loginUser.getId()));
    }

    private ReviewDecision toDecision(String value, MultiValueMap<String, String> params) {
        String[] parts = value.split("_", -1);
        try {
            if (parts.length == 2) {
                long id = Long.parseLong(parts[0]);
                String category = params.getFirst("category-" + id);
                String action = params.getFirst("action-" + id);
                if (action == null) {
                    throw new IllegalArgumentException("결정이 없습니다.");
                }
                return new ReviewDecision(id, Long.parseLong(parts[1]), DraftAction.valueOf(action),
                        category == null || category.isBlank() ? null : Long.parseLong(category),
                        params.getFirst("tags-" + id), params.getFirst("memo-" + id),
                        blankToNull(params.getFirst("expiry-choice-" + id), ExpiryChoice::valueOf),
                        blankToNull(params.getFirst("expiry-date-" + id), LocalDate::parse));
            }
        } catch (IllegalArgumentException | DateTimeParseException e) {
            // 아래에서 잘못된 요청으로 처리한다. (숫자 형식, 알 수 없는 결정, 빠진 값)
        }
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
    }

    private static <T> T blankToNull(String value, Function<String, T> parser) {
        return value == null || value.isBlank() ? null : parser.apply(value);
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }
}
