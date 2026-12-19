package com.restaurantos.controller;

import com.restaurantos.common.dto.dish.DishResponseDto;
import com.restaurantos.config.SecurityConfig;
import com.restaurantos.repository.UserRepository;
import com.restaurantos.security.JwtTokenProvider;
import com.restaurantos.service.DishService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(DishController.class)
@Import(SecurityConfig.class)
class DishControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private DishService dishService;

    @MockBean
    private JwtTokenProvider jwtTokenProvider;

    @MockBean
    private UserRepository userRepository;

    @Test
    void getAllDishes_publicWithoutAuth_returnsAllShowcaseFieldsIncludingNullDescription() throws Exception {
        UUID dishWithDescId = UUID.randomUUID();
        UUID dishWithoutDescId = UUID.randomUUID();
        Instant now = Instant.now();

        DishResponseDto withDesc = new DishResponseDto(
                dishWithDescId,
                "Phở Bò Đặc Biệt",
                "Nước dùng ninh xương 12 giờ cùng nạm gầu mềm.",
                75000L,
                "MON_CHINH",
                null,
                "https://example.com/pho-bo.jpg",
                true,
                false,
                null,
                now,
                now,
                List.of(),
                List.of()
        );

        DishResponseDto withoutDesc = new DishResponseDto(
                dishWithoutDescId,
                "Trà Đá",
                null,
                5000L,
                "DO_UONG",
                null,
                null,
                true,
                false,
                null,
                now,
                now,
                List.of(),
                List.of()
        );

        when(dishService.getDishes(null, null, true)).thenReturn(List.of(withDesc, withoutDesc));

        mockMvc.perform(get("/api/v1/dishes"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].id").value(dishWithDescId.toString()))
                .andExpect(jsonPath("$.data[0].name").value("Phở Bò Đặc Biệt"))
                .andExpect(jsonPath("$.data[0].description").value("Nước dùng ninh xương 12 giờ cùng nạm gầu mềm."))
                .andExpect(jsonPath("$.data[0].price").value(75000))
                .andExpect(jsonPath("$.data[0].imageUrl").value("https://example.com/pho-bo.jpg"))
                .andExpect(jsonPath("$.data[0].category").value("MON_CHINH"))
                .andExpect(jsonPath("$.data[0].isAvailable").value(true))
                .andExpect(jsonPath("$.data[1].id").value(dishWithoutDescId.toString()))
                .andExpect(jsonPath("$.data[1].name").value("Trà Đá"))
                .andExpect(jsonPath("$.data[1].description").value(nullValue()))
                .andExpect(jsonPath("$.data[1].price").value(5000))
                .andExpect(jsonPath("$.data[1].category").value("DO_UONG"))
                .andExpect(jsonPath("$.data[1].isAvailable").value(true));

        verify(dishService).getDishes(null, null, true);
    }
}
