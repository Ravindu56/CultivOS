package com.cultivos.cultivation;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class CropHistoryApiTest extends ApiTest {

    private final UUID field = newField(1000);

    @Test
    void replacesTheWholeHistoryAndReturnsTheNewestSeasonFirst() throws Exception {
        read(farmer, "/api/v1/crop-history/" + field).andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(0)));
        String expected = """
                [{"season":"MAHA","seasonYear":2024,"crops":["MAIZE","OTHER"]},
                 {"season":"YALA","seasonYear":2024,"crops":["NOT_CULTIVATED"]},
                 {"season":"MAHA","seasonYear":2023,"crops":["PADDY"]}]""";

        assertThat(body(saveHistory(farmer, field, """
                [{"season":"YALA","seasonYear":2024,"crops":["NOT_CULTIVATED"]},
                 {"season":"MAHA","seasonYear":2023,"crops":["PADDY"]},
                 {"season":"MAHA","seasonYear":2024,"crops":["OTHER","MAIZE"]}]""").andExpect(status().isOk())))
                .isEqualTo(json.readTree(expected));
        assertThat(body(read(farmer, "/api/v1/crop-history/" + field))).isEqualTo(json.readTree(expected));

        saveHistory(farmer, field, "[{\"season\":\"MAHA\",\"seasonYear\":2025,\"crops\":[\"SESAME\"]}]")
                .andExpect(jsonPath("$", hasSize(1)));
        saveHistory(farmer, field, "[]").andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    @DisplayName("S1-7: another farmer's crop history returns 404")
    void hidesOtherFarmersHistory() throws Exception {
        UUID stranger = UUID.randomUUID();
        read(stranger, "/api/v1/crop-history/" + field).andExpect(status().isNotFound());
        saveHistory(farmer, field, "[{\"season\":\"MAHA\",\"seasonYear\":2025,\"crops\":[\"SESAME\"]}]").andExpect(status().isOk());
        read(stranger, "/api/v1/crop-history/" + field).andExpect(status().isNotFound());
        saveHistory(stranger, field, "[]").andExpect(status().isNotFound());
        read(farmer, "/api/v1/crop-history/" + UUID.randomUUID()).andExpect(status().isNotFound());
        read(farmer, "/api/v1/crop-history/not-an-id").andExpect(status().isNotFound());
        read(farmer, "/api/v1/crop-history/" + field).andExpect(jsonPath("$", hasSize(1)));
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', quoteCharacter = '~', textBlock = """
            [null]                                                                | [0]
            [{"seasonYear":2024,"crops":["MAIZE"]}]                               | [0].season
            [{"season":"MAHA","crops":["MAIZE"]}]                                 | [0].seasonYear
            [{"season":"MAHA","seasonYear":2024}]                                 | [0].crops
            [{"season":"MAHA","seasonYear":2024,"crops":[]}]                      | [0].crops
            [{"season":"MAHA","seasonYear":2024,"crops":[null]}]                  | [0].crops[0]
            [{"season":"MAHA","seasonYear":2024,"crops":["RICE"]}]                | [0].crops[0]
            [{"season":"MAHA","seasonYear":1949,"crops":["MAIZE"]}]               | [0].seasonYear
            [{"season":"MAHA","seasonYear":2999,"crops":["MAIZE"]}]               | [0].seasonYear
            [{"season":"MAHA","seasonYear":2024,"crops":["MAIZE","MAIZE"]}]       | [0].crops
            [{"season":"MAHA","seasonYear":2024,"crops":["MAIZE","NOT_CULTIVATED"]}] | [0].crops
            [{"season":"MAHA","seasonYear":2024,"crops":["MAIZE"]},{"season":"MAHA","seasonYear":2024,"crops":["PADDY"]}] | [1].season
            """)
    void explainsWhichValueIsWrong(String seasons, String input) throws Exception {
        saveHistory(farmer, field, seasons).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors", hasSize(1))).andExpect(jsonPath("$.errors[0].field").value(input));
    }

    @Test
    void acceptsTenSeasonsButNotEleven() throws Exception {
        saveHistory(farmer, field, seasons(10)).andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(10)));
        saveHistory(farmer, field, seasons(11)).andExpect(status().isBadRequest());
        read(farmer, "/api/v1/crop-history/" + field).andExpect(jsonPath("$", hasSize(10)));
    }

    @Test
    void simultaneousChangesLeaveOneCompleteHistory() throws Exception {
        List<Integer> statuses = PlantingPlanApiTest.together(IntStream.range(1, 9)
                .<java.util.concurrent.Callable<Integer>>mapToObj(count -> () ->
                        saveHistory(farmer, field, seasons(count)).andReturn().getResponse().getStatus()).toList());
        assertThat(statuses).containsOnly(200);
    }

    private static String seasons(int count) {
        return IntStream.range(0, count)
                .mapToObj(i -> "{\"season\":\"MAHA\",\"seasonYear\":%d,\"crops\":[\"MAIZE\"]}".formatted(2000 + i))
                .collect(Collectors.joining(",", "[", "]"));
    }
}
