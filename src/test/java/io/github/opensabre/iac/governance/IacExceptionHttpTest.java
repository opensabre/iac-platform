package io.github.opensabre.iac.governance;

import io.github.opensabre.webmvc.exception.DefaultWebMvcExceptionHandlerAdvice;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class IacExceptionHttpTest {
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new ErrorController())
            .setControllerAdvice(new IacExceptionHandlerAdvice(), new DefaultWebMvcExceptionHandlerAdvice())
            .build();

    @Test
    void preservesBusinessStateCode() throws Exception {
        mvc.perform(get("/business"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(IacErrorType.INVALID_STATE.getCode()));
    }

    @Test
    void infrastructureFailureUsesFrameworkHttp500() throws Exception {
        mvc.perform(get("/infrastructure"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.mesg").value(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("serialization failed"))));
    }

    @RestController
    static class ErrorController {
        @GetMapping("/business")
        void business() {
            throw IacException.invalidState("wrong state");
        }

        @GetMapping("/infrastructure")
        void infrastructure() {
            throw new IllegalStateException("serialization failed");
        }
    }
}
