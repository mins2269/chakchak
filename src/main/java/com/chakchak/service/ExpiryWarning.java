package com.chakchak.service;

import com.chakchak.domain.Screenshot;
import java.time.LocalDate;
import java.util.List;

/** 폴더에서 빼거나 지우기 전의 만료일 경고. 화면의 값과 상관없이 서버에서 다시 센다. */
public final class ExpiryWarning {

    private ExpiryWarning() {
    }

    public static String removing(long count) {
        return "만료일이 있는 사진이 " + count + "장 있어요. 폴더에서 빼면 만료 알림을 받지 못해요. 만료일은 그대로 남아요.";
    }

    public static String deleting(long count) {
        return "만료일이 있는 사진이 " + count + "장 있어요. 삭제하면 만료 알림도 함께 사라져요.";
    }

    /** 빼면 알림을 받지 못하게 되는 사진: 알림이 켜진 폴더에 있고 확인한 만료일이 지나지 않았다. */
    static void requireSeenBeforeRemoving(List<Screenshot> targets, int seen) {
        LocalDate today = LocalDate.now(Screenshot.ZONE);
        long count = targets.stream().filter(screenshot -> screenshot.isAlertTarget(today)).count();
        if (count > seen) {
            throw new ExpiryWarningRequiredException(removing(count));
        }
    }

    static void requireSeenBeforeDeleting(List<Screenshot> targets, int seen) {
        LocalDate today = LocalDate.now(Screenshot.ZONE);
        long count = targets.stream().filter(screenshot -> screenshot.hasPendingExpiry(today)).count();
        if (count > seen) {
            throw new ExpiryWarningRequiredException(deleting(count));
        }
    }
}
