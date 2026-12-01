package com.chakchak.security;

import org.springframework.security.web.authentication.rememberme.JdbcTokenRepositoryImpl;

/** Spring Security의 토큰 저장소에 기기 하나의 토큰을 지우는 기능을 더한다. */
public class LoginTokenRepository extends JdbcTokenRepositoryImpl {

    /** series는 자동 로그인한 기기(브라우저)마다 하나다. */
    public void removeSeries(String series) {
        getJdbcTemplate().update("delete from persistent_logins where series = ?", series);
    }
}
