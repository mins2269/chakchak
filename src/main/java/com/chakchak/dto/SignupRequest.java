package com.chakchak.dto;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.nio.charset.StandardCharsets;
import lombok.Getter;
import lombok.Setter;

/** 가입 화면의 입력값. 폼 바인딩을 위해 setter를 둔다. */
@Getter
@Setter
public class SignupRequest {

    private static final int BCRYPT_MAX_BYTES = 72;

    @NotBlank(message = "이메일을 입력해 주세요.")
    @Email(message = "이메일 형식이 아닙니다.")
    @Size(max = 254, message = "이메일은 254자까지 입력할 수 있습니다.")
    private String email;

    @NotNull(message = "비밀번호를 입력해 주세요.")
    @Size(min = 8, max = 64, message = "비밀번호는 8~64자로 입력해 주세요.")
    @Pattern(regexp = "(?s)(?=.*[A-Za-z])(?=.*[0-9]).*", message = "비밀번호에 영문과 숫자를 모두 넣어 주세요.")
    private String password;

    @AssertTrue(message = "이미지 저장에 동의해야 가입할 수 있습니다.")
    private boolean storageAgreed;

    public void setEmail(String email) {
        this.email = email == null ? null : email.strip();
    }

    @AssertTrue(message = "비밀번호가 너무 깁니다. 한글이나 특수 문자를 줄여 주세요.")
    public boolean isPasswordWithinByteLimit() {
        return password == null || password.getBytes(StandardCharsets.UTF_8).length <= BCRYPT_MAX_BYTES;
    }
}
