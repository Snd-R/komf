//! 通知相关 API DTO —— 对应 `snd.komf.api.notifications` 包。
use serde::{Deserialize, Serialize};

/// 对应 `KomfNotificationContext.kt` —— 模板渲染上下文。
#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct KomfNotificationContext {
    pub library: NotificationLibrary,
    pub series: NotificationSeries,
    pub books: Vec<NotificationBook>,
    pub media_server: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct NotificationLibrary {
    pub id: String,
    pub name: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct NotificationSeries {
    pub id: String,
    pub name: String,
    pub book_count: i32,
    pub metadata: NotificationSeriesMetadata,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct NotificationSeriesMetadata {
    #[serde(default)]
    pub status: String,
    #[serde(default)]
    pub title: String,
    #[serde(default)]
    pub title_sort: String,
    pub alternative_titles: Vec<NotificationAlternativeTitle>,
    #[serde(default)]
    pub summary: String,
    pub reading_direction: Option<String>,
    pub publisher: Option<String>,
    pub alternative_publishers: Vec<String>,
    pub age_rating: Option<i32>,
    pub language: Option<String>,
    pub genres: Vec<String>,
    pub tags: Vec<String>,
    pub total_book_count: Option<i32>,
    pub authors: Vec<NotificationAuthor>,
    pub release_year: Option<i32>,
    pub links: Vec<NotificationLink>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct NotificationAlternativeTitle {
    #[serde(default)]
    pub label: String,
    pub title: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct NotificationBook {
    pub id: String,
    pub name: String,
    #[serde(default)]
    pub number: i32,
    pub metadata: NotificationBookMetadata,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct NotificationBookMetadata {
    #[serde(default)]
    pub title: String,
    pub summary: Option<String>,
    #[serde(default)]
    pub number: String,
    #[serde(default)]
    pub number_sort: Option<String>,
    pub release_date: Option<String>,
    pub authors: Vec<NotificationAuthor>,
    pub tags: Vec<String>,
    pub isbn: Option<String>,
    pub links: Vec<NotificationLink>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct NotificationAuthor {
    pub name: String,
    pub role: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct NotificationLink {
    pub label: String,
    pub url: String,
}

/// 对应 `KomfDiscordRequest.kt` / `KomfAppriseRequest.kt`。
#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct KomfDiscordRequest {
    pub context: KomfNotificationContext,
    #[serde(default)]
    pub templates: Option<KomfDiscordTemplates>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct KomfAppriseRequest {
    pub context: KomfNotificationContext,
    #[serde(default)]
    pub templates: Option<KomfAppriseTemplates>,
}

/// 对应 `KomfDiscordRenderResult.kt` / `KomfAppriseRenderResult.kt`。
#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct KomfDiscordRenderResult {
    pub title: Option<String>,
    pub title_url: Option<String>,
    pub description: Option<String>,
    pub footer: Option<String>,
    pub fields: Vec<KomfDiscordRenderField>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct KomfDiscordRenderField {
    pub name: String,
    pub value: String,
    pub inline: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct KomfAppriseRenderResult {
    pub title: Option<String>,
    pub body: String,
}

/// 对应 `KomfDiscordTemplates.kt` / `KomfAppriseTemplates.kt`。
///
/// 与 `KomfMetadataJobResponse` 同一策略：序列化同时输出 Kotlin 契约键名
/// （`titleTemplate` / `nameTemplate` 等，Komelia 必填）与旧版 komf-rs 短名
/// （`title` / `name` 等，存量客户端沿用），两个方向的客户端都不破坏；
/// 反序列化通过 `alias` 两者均可。
#[derive(Debug, Clone, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct KomfDiscordTemplates {
    #[serde(rename = "titleTemplate", alias = "title")]
    pub title: Option<String>,
    #[serde(rename = "titleUrlTemplate", alias = "titleUrl")]
    pub title_url: Option<String>,
    #[serde(rename = "descriptionTemplate", alias = "description")]
    pub description: Option<String>,
    #[serde(rename = "footerTemplate", alias = "footer")]
    pub footer: Option<String>,
    #[serde(default)]
    pub fields: Vec<KomfDiscordTemplateField>,
}

impl Serialize for KomfDiscordTemplates {
    fn serialize<S: serde::Serializer>(&self, serializer: S) -> Result<S::Ok, S::Error> {
        use serde::ser::SerializeMap;
        let mut map = serializer.serialize_map(Some(9))?;
        // Kotlin 契约键名
        map.serialize_entry("titleTemplate", &self.title)?;
        map.serialize_entry("titleUrlTemplate", &self.title_url)?;
        map.serialize_entry("descriptionTemplate", &self.description)?;
        map.serialize_entry("footerTemplate", &self.footer)?;
        map.serialize_entry("fields", &self.fields)?;
        // 旧版 komf-rs 短名（向后兼容存量客户端）
        map.serialize_entry("title", &self.title)?;
        map.serialize_entry("titleUrl", &self.title_url)?;
        map.serialize_entry("description", &self.description)?;
        map.serialize_entry("footer", &self.footer)?;
        map.end()
    }
}

#[derive(Debug, Clone, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct KomfDiscordTemplateField {
    #[serde(rename = "nameTemplate", alias = "name")]
    pub name: Option<String>,
    #[serde(rename = "valueTemplate", alias = "value")]
    pub value: Option<String>,
    pub inline: Option<bool>,
}

impl Serialize for KomfDiscordTemplateField {
    fn serialize<S: serde::Serializer>(&self, serializer: S) -> Result<S::Ok, S::Error> {
        use serde::ser::SerializeMap;
        let mut map = serializer.serialize_map(Some(5))?;
        map.serialize_entry("nameTemplate", &self.name)?;
        map.serialize_entry("valueTemplate", &self.value)?;
        map.serialize_entry("inline", &self.inline)?;
        map.serialize_entry("name", &self.name)?;
        map.serialize_entry("value", &self.value)?;
        map.end()
    }
}

#[derive(Debug, Clone, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct KomfAppriseTemplates {
    #[serde(rename = "titleTemplate", alias = "title")]
    pub title: Option<String>,
    #[serde(rename = "bodyTemplate", alias = "body")]
    pub body: Option<String>,
}

impl Serialize for KomfAppriseTemplates {
    fn serialize<S: serde::Serializer>(&self, serializer: S) -> Result<S::Ok, S::Error> {
        use serde::ser::SerializeMap;
        let mut map = serializer.serialize_map(Some(4))?;
        map.serialize_entry("titleTemplate", &self.title)?;
        map.serialize_entry("bodyTemplate", &self.body)?;
        map.serialize_entry("title", &self.title)?;
        map.serialize_entry("body", &self.body)?;
        map.end()
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn apprise_templates_use_kotlin_contract_keys() {
        let tpl = KomfAppriseTemplates {
            title: Some("t".into()),
            body: None,
        };
        let v = serde_json::to_value(&tpl).unwrap();
        assert_eq!(v["titleTemplate"], "t");
        assert_eq!(v["title"], "t");
        assert!(v.get("bodyTemplate").is_some());
        assert!(v.get("body").is_some());
        // 兼容旧 Rust 短名
        let old: KomfAppriseTemplates =
            serde_json::from_str(r#"{"title":"a","body":"b"}"#).unwrap();
        assert_eq!(old.title.as_deref(), Some("a"));
        assert_eq!(old.body.as_deref(), Some("b"));
    }

    #[test]
    fn discord_templates_use_kotlin_contract_keys() {
        let tpl = KomfDiscordTemplates {
            title: Some("t".into()),
            title_url: Some("u".into()),
            description: Some("d".into()),
            footer: Some("f".into()),
            fields: vec![KomfDiscordTemplateField {
                name: Some("n".into()),
                value: Some("v".into()),
                inline: Some(true),
            }],
        };
        let v = serde_json::to_value(&tpl).unwrap();
        assert_eq!(v["titleTemplate"], "t");
        assert_eq!(v["titleUrlTemplate"], "u");
        assert_eq!(v["descriptionTemplate"], "d");
        assert_eq!(v["footerTemplate"], "f");
        assert_eq!(v["fields"][0]["nameTemplate"], "n");
        assert_eq!(v["fields"][0]["valueTemplate"], "v");
        // 旧短名同时输出，存量客户端不受影响
        assert_eq!(v["title"], "t");
        assert_eq!(v["titleUrl"], "u");
        assert_eq!(v["description"], "d");
        assert_eq!(v["footer"], "f");
        assert_eq!(v["fields"][0]["name"], "n");
        assert_eq!(v["fields"][0]["value"], "v");
        // 兼容旧 Rust 短名
        let old: KomfDiscordTemplates = serde_json::from_str(
            r#"{"title":"t","titleUrl":"u","description":"d","footer":"f","fields":[{"name":"n","value":"v","inline":true}]}"#,
        )
        .unwrap();
        assert_eq!(old.title.as_deref(), Some("t"));
        assert_eq!(old.fields[0].name.as_deref(), Some("n"));
    }
}
