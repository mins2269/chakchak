package com.chakchak.security;

import java.util.List;

import lombok.Getter;
import org.springframework.security.core.userdetails.User;

/** 로그인한 사용자. username은 이메일이고, 소유자 확인에는 id를 쓴다. 비밀번호는 없다. */
@Getter
public class LoginUser extends User {

    private final Long id;

    public LoginUser(Long id, String email) {
        super(email, "", List.of());
        this.id = id;
    }
}
