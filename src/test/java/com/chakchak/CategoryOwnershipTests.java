package com.chakchak;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.chakchak.repository.UserRepository;
import com.chakchak.service.CategoryNotFoundException;
import com.chakchak.service.CategoryService;
import com.chakchak.service.UserService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class CategoryOwnershipTests {

    @Autowired UserService userService;
    @Autowired UserRepository userRepository;
    @Autowired CategoryService categoryService;

    @Test
    void 본인의_카테고리만_조회한다() {
        Long mine = signUp("mine@example.com");
        Long other = signUp("other@example.com");
        Long myCategory = categoryService.findMine(mine).getFirst().id();

        assertThat(categoryService.findMine(mine)).hasSize(4)
                .doesNotContainAnyElementsOf(categoryService.findMine(other));
        assertThat(categoryService.getOwned(mine, myCategory).getId()).isEqualTo(myCategory);
        assertThatThrownBy(() -> categoryService.getOwned(other, myCategory))
                .isInstanceOf(CategoryNotFoundException.class);
    }

    private Long signUp(String email) {
        userService.signUp(email, "password1");
        return userRepository.findByEmail(email).orElseThrow().getId();
    }
}
