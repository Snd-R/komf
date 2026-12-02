//! 元数据相关 API DTO —— 对应 `snd.komf.api.metadata` 包。
use super::common::{
    KomfMediaType, KomfProviderSeriesId, KomfProviders, KomfServerLibraryId, KomfServerSeriesId,
};
use serde::{Deserialize, Deserializer, Serialize};

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct KomfIdentifyRequest {
    pub library_id: Option<KomfServerLibraryId>,
    pub series_id: KomfServerSeriesId,
    pub provider: KomfProviders,
    pub provider_series_id: KomfProviderSeriesId,
}

/// 对应 Kotlin `snd.komf.api.metadata.KomfMetadataJobResponse`（字段为 `jobId`）。
///
/// 序列化时同时输出 `id`（本仓 WebUI/脚本沿用）与 `jobId`（Kotlin 契约，
/// Komelia 等客户端反序列化时必填）；反序列化时两者任一均可。
#[derive(Debug, Clone)]
pub struct KomfMetadataJobResponse {
    pub id: KomfMetadataJobIdResponse,
}

impl Serialize for KomfMetadataJobResponse {
    fn serialize<S: serde::Serializer>(&self, serializer: S) -> Result<S::Ok, S::Error> {
        use serde::ser::SerializeMap;
        let mut map = serializer.serialize_map(Some(2))?;
        map.serialize_entry("id", &self.id)?;
        map.serialize_entry("jobId", &self.id)?;
        map.end()
    }
}

impl<'de> Deserialize<'de> for KomfMetadataJobResponse {
    fn deserialize<D: Deserializer<'de>>(deserializer: D) -> Result<Self, D::Error> {
        #[derive(Deserialize)]
        struct Helper {
            id: Option<KomfMetadataJobIdResponse>,
            #[serde(rename = "jobId")]
            job_id: Option<KomfMetadataJobIdResponse>,
        }
        let helper = Helper::deserialize(deserializer)?;
        let id = helper
            .id
            .or(helper.job_id)
            .ok_or_else(|| serde::de::Error::missing_field("jobId"))?;
        Ok(KomfMetadataJobResponse { id })
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(transparent)]
pub struct KomfMetadataJobIdResponse(pub String);

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct KomfMetadataSeriesSearchResult {
    pub url: Option<String>,
    #[serde(default)]
    pub image_url: Option<String>,
    pub title: String,
    pub provider: KomfProviders,
    pub result_id: KomfProviderSeriesId,
    /// 搜索结果显示用：provider 返回条目的媒体类型（Bangumi 按 platform 填充）。
    /// Rust 扩展：按库配置 libraryType 过滤显示结果。Kotlin 无此字段。
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub media_type: Option<KomfMediaType>,
    /// 搜索结果显示用：provider 返回条目的内容语言（BCP 47，如 zh/ja/en）。
    /// Rust 扩展：脚本展示/过滤用。Kotlin 无此字段。
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub language: Option<String>,
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn job_response_serializes_both_id_and_job_id() {
        let resp = KomfMetadataJobResponse {
            id: KomfMetadataJobIdResponse("abc123".into()),
        };
        let v = serde_json::to_value(&resp).unwrap();
        assert_eq!(v["id"], "abc123");
        assert_eq!(v["jobId"], "abc123");
    }

    #[test]
    fn job_response_deserializes_either_key() {
        let from_id: KomfMetadataJobResponse = serde_json::from_str(r#"{"id":"a"}"#).unwrap();
        let from_job_id: KomfMetadataJobResponse =
            serde_json::from_str(r#"{"jobId":"b"}"#).unwrap();
        assert_eq!(from_id.id.0, "a");
        assert_eq!(from_job_id.id.0, "b");
        assert!(serde_json::from_str::<KomfMetadataJobResponse>("{}").is_err());
    }
}
