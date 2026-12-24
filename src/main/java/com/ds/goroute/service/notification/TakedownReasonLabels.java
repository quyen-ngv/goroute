package com.ds.goroute.service.notification;

import com.ds.goroute.type.TakedownReason;

import java.util.Map;

/**
 * Server-side wording of {@link TakedownReason} for pushes and for app versions that do not
 * know the moderation notification types (they show the pre-rendered title/body from the data).
 * The app has its own catalog keys ({@code moderation.reasons.*}); these only cover the push.
 */
public final class TakedownReasonLabels {

    private static final Map<String, String> SENTENCES = Map.ofEntries(
            Map.entry("en", "Reason: %s. Tap for details"),
            Map.entry("vi", "Lý do: %s. Chạm để xem chi tiết"),
            Map.entry("ja", "理由：%s。タップして詳細を確認"),
            Map.entry("ko", "사유: %s. 탭하여 자세히 보기"),
            Map.entry("hi", "कारण: %s। विवरण के लिए टैप करें"),
            Map.entry("ru", "Причина: %s. Нажмите, чтобы узнать подробнее"),
            Map.entry("th", "เหตุผล: %s แตะเพื่อดูรายละเอียด"),
            Map.entry("zh-TW", "原因：%s。點一下查看詳情"),
            Map.entry("zh-CN", "原因：%s。点按查看详情"),
            Map.entry("fr", "Motif : %s. Touchez pour en savoir plus"),
            Map.entry("de", "Grund: %s. Tippe für Details"),
            Map.entry("es", "Motivo: %s. Toca para ver los detalles"));

    /** The same without the tap hint, for app versions that cannot open the takedown screen. */
    private static final Map<String, String> REASON_ONLY = Map.ofEntries(
            Map.entry("en", "Reason: %s"),
            Map.entry("vi", "Lý do: %s"),
            Map.entry("ja", "理由：%s"),
            Map.entry("ko", "사유: %s"),
            Map.entry("hi", "कारण: %s"),
            Map.entry("ru", "Причина: %s"),
            Map.entry("th", "เหตุผล: %s"),
            Map.entry("zh-TW", "原因：%s"),
            Map.entry("zh-CN", "原因：%s"),
            Map.entry("fr", "Motif : %s"),
            Map.entry("de", "Grund: %s"),
            Map.entry("es", "Motivo: %s"));

    /** SPAM, OFFENSIVE, MISLEADING, COPYRIGHT, PERSONAL_DATA, HATE_HARASSMENT, OTHER. */
    private static final Map<String, String[]> LABELS = Map.ofEntries(
            Map.entry("en", new String[]{"Spam or advertising", "Offensive content", "False or unrelated information",
                    "Copyright or someone else's photo", "Personal information", "Hate speech or harassment",
                    "Breaks the community guidelines"}),
            Map.entry("vi", new String[]{"Spam hoặc quảng cáo", "Nội dung phản cảm", "Thông tin sai hoặc không liên quan",
                    "Vi phạm bản quyền hoặc dùng ảnh của người khác", "Chứa thông tin cá nhân",
                    "Ngôn từ thù ghét hoặc quấy rối", "Vi phạm quy tắc cộng đồng"}),
            Map.entry("ja", new String[]{"スパム・宣伝", "不快なコンテンツ", "誤った情報・無関係な内容", "著作権侵害・他人の写真",
                    "個人情報", "ヘイト・嫌がらせ", "コミュニティガイドライン違反"}),
            Map.entry("ko", new String[]{"스팸 또는 광고", "불쾌한 콘텐츠", "잘못되었거나 관련 없는 정보", "저작권 침해 또는 타인의 사진",
                    "개인정보", "혐오 발언 또는 괴롭힘", "커뮤니티 가이드라인 위반"}),
            Map.entry("hi", new String[]{"स्पैम या विज्ञापन", "आपत्तिजनक सामग्री", "गलत या असंबंधित जानकारी",
                    "कॉपीराइट या किसी और की फ़ोटो", "निजी जानकारी", "नफ़रत भरी भाषा या उत्पीड़न",
                    "समुदाय दिशानिर्देशों का उल्लंघन"}),
            Map.entry("ru", new String[]{"Спам или реклама", "Оскорбительный контент", "Ложная или нерелевантная информация",
                    "Нарушение авторских прав или чужое фото", "Личные данные", "Язык вражды или травля",
                    "Нарушение правил сообщества"}),
            Map.entry("th", new String[]{"สแปมหรือโฆษณา", "เนื้อหาไม่เหมาะสม", "ข้อมูลเท็จหรือไม่เกี่ยวข้อง",
                    "ละเมิดลิขสิทธิ์หรือใช้รูปของผู้อื่น", "ข้อมูลส่วนบุคคล", "ถ้อยคำแสดงความเกลียดชังหรือการคุกคาม",
                    "ละเมิดหลักเกณฑ์ชุมชน"}),
            Map.entry("zh-TW", new String[]{"垃圾訊息或廣告", "令人不適的內容", "不實或無關的資訊", "侵犯著作權或使用他人照片",
                    "個人資料", "仇恨言論或騷擾", "違反社群守則"}),
            Map.entry("zh-CN", new String[]{"垃圾信息或广告", "令人不适的内容", "不实或无关的信息", "侵犯版权或使用他人照片",
                    "个人信息", "仇恨言论或骚扰", "违反社区准则"}),
            Map.entry("fr", new String[]{"Spam ou publicité", "Contenu choquant", "Information fausse ou hors sujet",
                    "Droits d'auteur ou photo d'une autre personne", "Données personnelles",
                    "Discours haineux ou harcèlement", "Non-respect des règles de la communauté"}),
            Map.entry("de", new String[]{"Spam oder Werbung", "Anstößiger Inhalt", "Falsche oder unpassende Angaben",
                    "Urheberrecht oder Foto einer anderen Person", "Persönliche Daten", "Hassrede oder Belästigung",
                    "Verstoß gegen die Community-Richtlinien"}),
            Map.entry("es", new String[]{"Spam o publicidad", "Contenido ofensivo", "Información falsa o no relacionada",
                    "Derechos de autor o foto de otra persona", "Datos personales", "Discurso de odio o acoso",
                    "Incumple las normas de la comunidad"}));

    private TakedownReasonLabels() {
    }

    /** The reason in {@code language} (any form NotificationLanguage accepts); OTHER when unknown. */
    public static String label(String reasonCode, String language) {
        String lang = NotificationLanguage.normalize(language);
        String[] labels = LABELS.getOrDefault(lang, LABELS.get(NotificationLanguage.DEFAULT));
        return labels[parse(reasonCode).ordinal()];
    }

    /** "Lý do: Spam hoặc quảng cáo. Chạm để xem chi tiết" in {@code language}. */
    public static String sentence(String reasonCode, String language) {
        String lang = NotificationLanguage.normalize(language);
        return String.format(SENTENCES.getOrDefault(lang, SENTENCES.get(NotificationLanguage.DEFAULT)),
                label(reasonCode, lang));
    }

    /** "Lý do: Spam hoặc quảng cáo" in {@code language}. */
    public static String reasonLine(String reasonCode, String language) {
        String lang = NotificationLanguage.normalize(language);
        return String.format(REASON_ONLY.getOrDefault(lang, REASON_ONLY.get(NotificationLanguage.DEFAULT)),
                label(reasonCode, lang));
    }

    private static TakedownReason parse(String reasonCode) {
        if (reasonCode == null) {
            return TakedownReason.OTHER;
        }
        try {
            return TakedownReason.valueOf(reasonCode);
        } catch (IllegalArgumentException exception) {
            return TakedownReason.OTHER;
        }
    }
}
