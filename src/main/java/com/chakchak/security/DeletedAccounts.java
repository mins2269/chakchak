package com.chakchak.security;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/**
 * 탈퇴한 계정. 다른 기기에 남은 로그인 세션을 끊는 데 쓴다.
 * 세션과 함께 메모리에 두므로 서버가 한 대일 때 맞고, 다시 시작하면 세션도 함께 사라진다.
 */
@Component
public class DeletedAccounts {

    private final Set<String> accounts = ConcurrentHashMap.newKeySet();

    public void add(LoginUser user) {
        accounts.add(key(user));
    }

    boolean contains(LoginUser user) {
        return accounts.contains(key(user));
    }

    private static String key(LoginUser user) {
        return user.getId() + ":" + user.getUsername();
    }
}
