package ie.yuetong.reconciliation;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

/** Starts the whole application and calls the endpoint. */
@SpringBootTest(properties = "spring.datasource.url=${TEST_DB_URL}")
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "TEST_DB_URL", matches = ".+")
class ReconciliationApiTest {

    @Autowired
    private MockMvc mvc;

    @Test
    void returnsAReport() throws Exception {
        // No test writes to 2020, so this day is always empty.
        mvc.perform(get("/reconciliation").param("from", "2020-01-01").param("to", "2020-01-01"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.from").value("2020-01-01"))
                .andExpect(jsonPath("$.paymentsChecked").value(0))
                .andExpect(jsonPath("$.balanced").value(true));
    }

    @Test
    void rejectsAPeriodThatEndsBeforeItStarts() throws Exception {
        mvc.perform(get("/reconciliation").param("from", "2026-12-12").param("to", "2026-12-11"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("'to' must not be before 'from'"));
    }

    @Test
    void rejectsSomethingThatIsNotADate() throws Exception {
        mvc.perform(get("/reconciliation").param("from", "yesterday").param("to", "2026-12-12"))
                .andExpect(status().isBadRequest());
    }
}
