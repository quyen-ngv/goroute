package com.ds.goroute.service.notification;

import com.ds.goroute.type.NotificationType;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class NotificationTemplateRendererTest {

    private static final String[] SUPPORTED_LANGUAGES = {
            "en", "vi", "hi", "ja", "ko", "ru", "th", "zh-TW", "zh-CN", "fr", "de", "es"
    };

    private final NotificationTemplateRenderer renderer = new NotificationTemplateRenderer();

    @Test
    void everyVietnameseNotificationBodyHasTerminalPunctuation() {
        Map<String, Object> data = completeData();

        for (NotificationType type : NotificationType.values()) {
            NotificationMessage message = renderer.render(type, data, "vi");

            assertThat(message.body())
                    .as("Vietnamese body for %s", type)
                    .matches(".*[.!?…。！？।][”\"')\\]]?$");
        }
    }

    @Test
    void aPersonalExpenseNamesTheShareAndNoTrip() {
        Map<String, Object> data = Map.of("personal", true, "actorName", "An", "expenseName", "Lẩu",
                "amount", 300000, "shareAmount", 100000, "currency", "VND");
        for (String language : SUPPORTED_LANGUAGES) {
            NotificationMessage message = renderer.render(NotificationType.EXPENSE_ADDED, data, language);
            assertThat(message.body()).as("%s body", language).contains("An", "Lẩu", "100000 VND")
                    .doesNotContain("{tripName}");
        }
    }

    @Test
    void aiTripCreatedMentionsTheVideoOnlyWhenItCameFromOne() {
        for (String language : SUPPORTED_LANGUAGES) {
            String planned = renderer.render(NotificationType.AI_TRIP_CREATED, Map.of("source", "AI"), language).body();
            String fromVideo = renderer.render(NotificationType.AI_TRIP_CREATED, Map.of("source", "VIDEO"), language).body();
            assertThat(planned).as("%s wording", language).isNotEqualTo(fromVideo);
        }
        assertThat(renderer.render(NotificationType.AI_TRIP_CREATED, Map.of(), "en").body())
                .doesNotContain("video");
        assertThat(renderer.render(NotificationType.AI_TRIP_CREATED, Map.of("source", "VIDEO"), "en").body())
                .contains("video");
    }

    @Test
    void scheduledSummaryIsLocalizedForEverySupportedAppLanguage() {
        Map<String, Object> data = completeData();
        Map<String, String> expectedFragments = Map.of(
                "en", "You spent",
                "vi", "Bạn đã chi",
                "hi", "आपने",
                "ja", "使いました",
                "ko", "사용했습니다",
                "ru", "Вы потратили",
                "th", "คุณใช้จ่าย",
                "zh-TW", "共花費"
        );

        expectedFragments.forEach((language, fragment) -> {
            NotificationMessage message = renderer.render(
                    NotificationType.TRIP_SUMMARY,
                    data,
                    language
            );

            assertThat(message.body()).contains(fragment).doesNotContain("{");
        });
    }

    @Test
    void existingExpenseNotificationIsLocalizedForEverySupportedAppLanguage() {
        Map<String, String> expectedTitles = Map.of(
                "en", "New expense",
                "vi", "Có chi phí mới",
                "hi", "नया खर्च जोड़ा गया",
                "ja", "支出を追加",
                "ko", "비용이 추가되었습니다",
                "ru", "Добавлен расход",
                "th", "เพิ่มค่าใช้จ่ายแล้ว",
                "zh-TW", "新增支出"
        );

        expectedTitles.forEach((language, title) -> assertThat(
                renderer.render(NotificationType.EXPENSE_ADDED, completeData(), language).title()
        ).isEqualTo(title));
    }

    @Test
    void everyNotificationIsCompleteAndCleanInEverySupportedLanguage() {
        Map<String, Object> data = completeData();

        for (String language : SUPPORTED_LANGUAGES) {
            for (NotificationType type : NotificationType.values()) {
                NotificationMessage message = renderer.render(type, data, language);

                assertThat(message.title())
                        .as("%s title for %s", language, type)
                        .isNotBlank()
                        .doesNotContain("{")
                        .doesNotContain("Ã", "Â", "â€", "�");
                assertThat(message.body())
                        .as("%s body for %s", language, type)
                        .isNotBlank()
                        .doesNotContain("{")
                        .doesNotContain("Ã", "Â", "â€", "�")
                        .matches(".*[.!?…。！？।][”\"')\\]]?$");
            }
        }
    }

    @Test
    void localizedCopyNeverFallsBackToEnglish() {
        Map<String, Object> data = completeData();

        for (NotificationType type : NotificationType.values()) {
            if (type == NotificationType.ADMIN_ANNOUNCEMENT
                    || type == NotificationType.ADMIN_MESSAGE) {
                continue;
            }
            NotificationMessage english = renderer.render(type, data, "en");
            for (String language : SUPPORTED_LANGUAGES) {
                if ("en".equals(language)) {
                    continue;
                }
                NotificationMessage localized = renderer.render(type, data, language);
                assertThat(localized)
                        .as("localized copy for %s in %s", type, language)
                        .isNotEqualTo(english);
            }
        }
    }

    @Test
    void theWeatherAlertNamesTheForecastInTheReadersLanguageAndTheDay() {
        Map<String, Object> data = completeData();

        NotificationMessage vietnamese = renderer.render(NotificationType.TRIP_DAY_WEATHER_ALERT, data, "vi");
        NotificationMessage english = renderer.render(NotificationType.TRIP_DAY_WEATHER_ALERT, data, "en");
        NotificationMessage japanese = renderer.render(NotificationType.TRIP_DAY_WEATHER_ALERT, data, "ja");

        assertThat(vietnamese.title()).isEqualTo("Dự báo ngày mai: Mưa to");
        assertThat(vietnamese.body()).contains("Ngày 2", "Bangkok");
        assertThat(english.title()).isEqualTo("Tomorrow's forecast: Heavy rain");
        // Forecast words exist in English and Vietnamese only; other languages show English.
        assertThat(japanese.title()).contains("Heavy rain");
    }

    @Test
    void simplifiedChineseHasItsOwnCopyAndDeviceTagsMapToIt() {
        Map<String, Object> data = completeData();

        assertThat(renderer.render(NotificationType.EXPENSE_ADDED, data, "zh-CN").title()).isEqualTo("新增支出");
        assertThat(renderer.render(NotificationType.TRIP_SUMMARY, data, "zh-Hans-CN").body()).contains("个地点");
        assertThat(renderer.render(NotificationType.TRIP_SUMMARY, data, "zh-HK").body()).contains("個地點");
        assertThat(renderer.render(NotificationType.EXPENSE_ADDED, data, "fr-CA").title()).isEqualTo("Nouvelle dépense");
        assertThat(renderer.render(NotificationType.EXPENSE_ADDED, data, "pt-BR").title()).isEqualTo("New expense");
    }

    @Test
    void groupedPaymentReminderNamesTheCountAndTotalOnlyWhenThereIsOne() {
        Map<String, Object> data = new HashMap<>();
        data.put("actorName", "An");
        data.put("expenseCount", 3);
        data.put("amount", "200000");
        data.put("currency", "VND");

        assertThat(renderer.render(NotificationType.PAYMENT_REMINDER, data, "vi").body())
                .isEqualTo("An nhắc bạn thanh toán 3 khoản chi, tổng 200000 VND.");

        data.put("amount", "");
        data.put("currency", "");
        assertThat(renderer.render(NotificationType.PAYMENT_REMINDER, data, "en").body())
                .isEqualTo("An reminded you about 3 unpaid expenses.");

        data.put("expenseCount", 1);
        data.put("amount", "100");
        data.put("currency", "THB");
        data.put("expenseDescription", "Dinner");
        assertThat(renderer.render(NotificationType.PAYMENT_REMINDER, data, "en").body())
                .contains("“Dinner”");
    }

    private Map<String, Object> completeData() {
        Map<String, Object> data = new HashMap<>();
        data.put("title", "Thông báo");
        data.put("body", "Nội dung");
        data.put("actorName", "An");
        data.put("tripName", "Bangkok");
        data.put("expenseName", "Dinner");
        data.put("expenseDescription", "Dinner");
        data.put("amount", "100");
        data.put("currency", "THB");
        data.put("activityName", "Temple");
        data.put("memberName", "Binh");
        data.put("newMemberName", "Binh");
        data.put("removedMemberName", "Binh");
        data.put("guestName", "Guest");
        data.put("linkedUserName", "User");
        data.put("payerName", "An");
        data.put("payeeName", "Binh");
        data.put("isPaid", true);
        data.put("itemName", "Temple");
        data.put("itemKind", "place");
        data.put("preparationLeadMinutes", 120);
        data.put("nextItemName", "Museum");
        data.put("nextItemKind", "booking");
        data.put("totalExpense", "2500");
        data.put("placesCount", 4);
        data.put("outstandingAmount", "300");
        data.put("hasOutstandingDebt", true);
        data.put("payeeNames", "Binh");
        data.put("meetupTitle", "chạy bộ quanh hồ Tây");
        data.put("hostName", "Linh");
        data.put("userName", "Minh");
        data.put("reason", "Trời mưa");
        data.put("dayNumber", 2);
        data.put("stopsCount", 4);
        data.put("dayStops", "08:00 Temple · 10:00 Museum · 12:00 Market · +1");
        data.put("weather", "Heavy rain");
        data.put("weatherVi", "Mưa to");
        data.put("resetTime", "00:00 12/10/2026 (GMT+7)");
        data.put("operation", "AUTOCOMPLETE");
        data.put("rejectedCount", 50);
        data.put("api", "SEARCH");
        data.put("usedPercent", 80);
        return data;
    }
}
