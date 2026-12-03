use crate::content;
use crate::error::{Error, Result};
use crate::instances::{self, Instance, ModpackInfo};
use crate::modpack::{self, ImportResult};
use crate::net::{self, DownloadItem};
use crate::storage;
use crate::tasks::Reporter;
use serde::Serialize;
use serde_json::{json, Value};
use std::collections::HashMap;
use std::io::Read;
use std::path::{Path, PathBuf};

const FTB_API: &str = "https://api.feed-the-beast.com/v1/modpacks/public/modpack";
const ATL_API: &str = "https://api.atlauncher.com/v1/packs/full/public";
const ATL_CDN: &str = "https://download.nodecdn.net/containers/atl/";
const ATL_ICONS: &str = "https://cdn.atlcdn.net/images/packs/";
const TECHNIC_API: &str = "https://api.technicpack.net";
const LEGACY_FTB: &str = "https://dist.creeper.host/FTB2";

#[derive(Serialize, Clone, Default)]
#[serde(rename_all = "camelCase")]
pub struct PackVersion {
    pub id: String,
    pub name: String,
    pub minecraft: String,
}

#[derive(Serialize, Clone, Default)]
#[serde(rename_all = "camelCase")]
pub struct PackHit {
    pub id: String,
    pub name: String,
    pub summary: String,
    pub author: String,
    pub icon: String,
    pub downloads: u64,
    pub url: String,
    pub versions: Vec<PackVersion>,
}

fn matches(query: &str, fields: &[&str]) -> bool {
    let q = query.trim().to_lowercase();
    q.is_empty() || fields.iter().any(|f| f.to_lowercase().contains(&q))
}

fn strip_html(text: &str) -> String {
    let mut out = String::new();
    let mut tag = false;
    for c in text.replace("<br>", " ").replace("<br/>", " ").chars() {
        match c {
            '<' => tag = true,
            '>' => tag = false,
            _ if !tag => out.push(c),
            _ => {}
        }
    }
    out.split_whitespace().collect::<Vec<_>>().join(" ")
}

async fn ftb_pack(id: u64) -> Option<Value> {
    net::get_json_cached::<Value>(&format!("{FTB_API}/{id}"), &format!("ftb-pack-{id}"), 3600).await.ok().filter(|v| v["status"] == "success")
}

fn ftb_minecraft(targets: &Value) -> String {
    targets.as_array().and_then(|t| t.iter().find(|x| x["type"] == "game")).and_then(|x| x["version"].as_str()).unwrap_or("").to_string()
}

async fn search_ftb(query: &str) -> Result<Vec<PackHit>> {
    let ids: Vec<u64> = if query.trim().is_empty() {
        let all: Value = net::get_json_cached(&format!("{FTB_API}/all"), "ftb-all", 3600).await?;
        all["packs"].as_array().map(|a| a.iter().filter_map(Value::as_u64).collect()).unwrap_or_default()
    } else {
        let found: Value = net::get_json(&format!("{FTB_API}/search/40?term={}", urlencode(query))).await?;
        found["packs"].as_array().map(|a| a.iter().filter_map(Value::as_u64).collect()).unwrap_or_default()
    };
    let packs = futures_util::future::join_all(ids.into_iter().take(40).map(ftb_pack)).await;
    let mut out: Vec<PackHit> = packs
        .into_iter()
        .flatten()
        .map(|p| {
            let mut versions: Vec<PackVersion> = p["versions"]
                .as_array()
                .map(|a| a.iter().map(|v| PackVersion { id: v["id"].as_u64().unwrap_or(0).to_string(), name: v["name"].as_str().unwrap_or("").into(), minecraft: ftb_minecraft(&v["targets"]) }).collect())
                .unwrap_or_default();
            versions.reverse();
            PackHit {
                id: p["id"].as_u64().unwrap_or(0).to_string(),
                name: p["name"].as_str().unwrap_or("").into(),
                summary: p["synopsis"].as_str().unwrap_or("").into(),
                author: p["authors"][0]["name"].as_str().unwrap_or("FTB").into(),
                icon: p["art"].as_array().and_then(|a| a.iter().find(|x| x["type"] == "square").or_else(|| a.first())).and_then(|x| x["url"].as_str()).unwrap_or("").into(),
                downloads: p["installs"].as_u64().unwrap_or(0),
                url: format!("https://www.feed-the-beast.com/modpacks/{}", p["slug"].as_str().unwrap_or("")),
                versions,
            }
        })
        .collect();
    out.sort_by(|a, b| b.downloads.cmp(&a.downloads));
    Ok(out)
}

async fn search_atl(query: &str) -> Result<Vec<PackHit>> {
    let all: Value = net::get_json_cached(ATL_API, "atl-packs", 3600).await?;
    Ok(all["data"]
        .as_array()
        .map(|packs| {
            packs
                .iter()
                .filter(|p| matches(query, &[p["name"].as_str().unwrap_or(""), p["description"].as_str().unwrap_or("")]))
                .map(|p| {
                    let safe = p["safeName"].as_str().unwrap_or("");
                    PackHit {
                        id: safe.into(),
                        name: p["name"].as_str().unwrap_or("").into(),
                        summary: strip_html(p["description"].as_str().unwrap_or("")),
                        author: String::new(),
                        icon: format!("{ATL_ICONS}{}.png", safe.to_lowercase()),
                        downloads: 0,
                        url: p["websiteURL"].as_str().unwrap_or("").into(),
                        versions: p["versions"]
                            .as_array()
                            .map(|a| a.iter().map(|v| PackVersion { id: v["version"].as_str().unwrap_or("").into(), name: v["version"].as_str().unwrap_or("").into(), minecraft: v["minecraft"].as_str().unwrap_or("").into() }).collect())
                            .unwrap_or_default(),
                    }
                })
                .collect()
        })
        .unwrap_or_default())
}

fn urlencode(text: &str) -> String {
    text.bytes()
        .map(|b| match b {
            b'A'..=b'Z' | b'a'..=b'z' | b'0'..=b'9' | b'-' | b'_' | b'.' | b'~' => (b as char).to_string(),
            _ => format!("%{b:02X}"),
        })
        .collect()
}

async fn search_technic(query: &str) -> Result<Vec<PackHit>> {
    let term = if query.trim().is_empty() { "tekkit" } else { query.trim() };
    let found: Value = net::get_json(&format!("{TECHNIC_API}/search?q={}&build=999", urlencode(term))).await?;
    Ok(found["modpacks"]
        .as_array()
        .map(|a| {
            a.iter()
                .map(|m| PackHit {
                    id: m["slug"].as_str().unwrap_or("").into(),
                    name: m["name"].as_str().unwrap_or("").into(),
                    icon: m["iconUrl"].as_str().unwrap_or("").into(),
                    url: m["url"].as_str().unwrap_or("").into(),
                    versions: vec![PackVersion { id: "recommended".into(), name: "Recommended".into(), minecraft: String::new() }],
                    ..Default::default()
                })
                .collect()
        })
        .unwrap_or_default())
}

fn unescape(text: &str) -> String {
    text.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&#39;", "'").replace("&amp;", "&")
}

pub fn parse_legacy_xml(xml: &str) -> Vec<HashMap<String, String>> {
    let mut out = Vec::new();
    let mut rest = xml;
    while let Some(start) = rest.find("<modpack ") {
        rest = &rest[start + 9..];
        let end = rest.find('>').unwrap_or(rest.len());
        let mut attrs = HashMap::new();
        let mut body = &rest[..end];
        while let Some(eq) = body.find("=\"") {
            let key = body[..eq].trim().to_string();
            let after = &body[eq + 2..];
            let Some(close) = after.find('"') else { break };
            attrs.insert(key, unescape(&after[..close]));
            body = &after[close + 1..];
        }
        out.push(attrs);
        rest = &rest[end..];
    }
    out
}

async fn legacy_packs() -> Result<Vec<HashMap<String, String>>> {
    let path = storage::cache_dir().join("meta").join("legacy-ftb.xml");
    let fresh = std::fs::metadata(&path).and_then(|m| m.modified()).ok().and_then(|t| t.elapsed().ok()).is_some_and(|a| a.as_secs() < 6 * 3600);
    let text = if fresh {
        std::fs::read_to_string(&path)?
    } else {
        let bytes = net::get_bytes(&format!("{LEGACY_FTB}/static/modpacks.xml")).await?;
        let _ = storage::write_bytes_atomic(&path, &bytes);
        String::from_utf8_lossy(&bytes).into_owned()
    };
    Ok(parse_legacy_xml(&text))
}

async fn search_legacy(query: &str) -> Result<Vec<HashMap<String, String>>> {
    Ok(legacy_packs().await?.into_iter().filter(|p| matches(query, &[p.get("name").map(String::as_str).unwrap_or(""), p.get("author").map(String::as_str).unwrap_or("")])).collect())
}

fn legacy_hit(p: &HashMap<String, String>) -> PackHit {
    let get = |k: &str| p.get(k).cloned().unwrap_or_default();
    let mut versions = vec![PackVersion { id: get("version"), name: get("version"), minecraft: get("mcVersion") }];
    for old in get("oldVersions").split(';').map(str::trim).filter(|v| !v.is_empty() && *v != get("version")) {
        versions.push(PackVersion { id: old.into(), name: old.into(), minecraft: get("mcVersion") });
    }
    PackHit {
        id: get("dir"),
        name: get("name"),
        summary: strip_html(&get("description")),
        author: get("author"),
        icon: if get("logo").is_empty() { String::new() } else { format!("{LEGACY_FTB}/static/{}", get("logo")) },
        downloads: 0,
        url: String::new(),
        versions,
    }
}

pub async fn search(platform: &str, query: &str) -> Result<Vec<PackHit>> {
    match platform {
        "ftb" => search_ftb(query).await,
        "atlauncher" => search_atl(query).await,
        "technic" => search_technic(query).await,
        "legacyftb" => Ok(search_legacy(query).await?.iter().map(legacy_hit).collect()),
        other => Err(Error::msg(format!("Unknown modpack platform: {other}"))),
    }
}

fn loader_version(name: &str, minecraft: &str, version: &str) -> (String, String) {
    match name {
        "forge" => ("forge".into(), if version.starts_with(&format!("{minecraft}-")) { version.into() } else { format!("{minecraft}-{version}") }),
        "neoforge" => ("neoforge".into(), if minecraft == "1.20.1" && !version.starts_with("1.20.1-") { format!("1.20.1-{version}") } else { version.into() }),
        "fabric" | "quilt" => (name.into(), version.into()),
        _ => ("vanilla".into(), String::new()),
    }
}

async fn start(template: Instance, warnings: &mut Vec<String>) -> Result<(Instance, PathBuf)> {
    let instance = instances::create_from(template)?;
    if let Err(e) = modpack::validate_versions(&instance, warnings).await {
        modpack::cleanup(&instance);
        return Err(e);
    }
    let game = instances::game_dir(&instance)?;
    Ok((instance, game))
}

async fn set_icon(instance: &mut Instance, url: &str) {
    if url.is_empty() {
        let _ = instances::save(instance);
        return;
    }
    if let Ok(bytes) = net::get_bytes(url).await {
        if modpack::is_image(&bytes) {
            if let Ok(dir) = instances::dir(&instance.id) {
                if storage::write_bytes_atomic(&dir.join("icon.png"), &bytes).is_ok() {
                    instance.icon = format!("custom:{}", instances::now());
                }
            }
        }
    }
    let _ = instances::save(instance);
}

async fn curseforge_urls(ids: &[(u64, u64)]) -> HashMap<u64, (String, String)> {
    if ids.is_empty() {
        return HashMap::new();
    }
    let file_ids: Vec<u64> = ids.iter().map(|(_, f)| *f).collect();
    let Ok(files) = content::curseforge_post("/mods/files", json!({ "fileIds": file_ids })).await else { return HashMap::new() };
    files["data"]
        .as_array()
        .map(|a| a.iter().filter_map(|f| Some((f["id"].as_u64()?, (f["downloadUrl"].as_str()?.to_string(), f["fileName"].as_str().unwrap_or("").to_string())))).collect())
        .unwrap_or_default()
}

async fn install_ftb(id: &str, version: &str, reporter: &Reporter) -> Result<ImportResult> {
    let pack = ftb_pack(id.parse().map_err(|_| Error::msg("Invalid FTB pack"))?).await.ok_or_else(|| Error::msg("That FTB pack was not found"))?;
    let version = if version.is_empty() {
        pack["versions"].as_array().and_then(|v| v.iter().rev().find(|x| x["type"] == "release").or_else(|| v.last())).and_then(|x| x["id"].as_u64()).map(|v| v.to_string()).unwrap_or_default()
    } else {
        version.to_string()
    };
    reporter.phase("Reading FTB pack");
    let manifest: Value = net::get_json(&format!("{FTB_API}/{id}/{version}")).await?;
    let minecraft = ftb_minecraft(&manifest["targets"]);
    let modloader = manifest["targets"].as_array().and_then(|t| t.iter().find(|x| x["type"] == "modloader"));
    let (loader, loader_version) = modloader.map(|m| loader_version(m["name"].as_str().unwrap_or(""), &minecraft, m["version"].as_str().unwrap_or(""))).unwrap_or(("vanilla".into(), String::new()));
    let name = pack["name"].as_str().unwrap_or("FTB pack").to_string();
    let template = Instance {
        name: name.clone(),
        minecraft,
        loader,
        loader_version,
        modpack: Some(ModpackInfo { source: "ftb".into(), name, version: manifest["name"].as_str().unwrap_or("").into(), project_id: id.into() }),
        ..Default::default()
    };
    let mut warnings = Vec::new();
    let (mut instance, game) = start(template, &mut warnings).await?;
    let result = async {
        let files: Vec<Value> = manifest["files"].as_array().cloned().unwrap_or_default().into_iter().filter(|f| f["serveronly"] != true).collect();
        let curse: Vec<(u64, u64)> = files.iter().filter(|f| f["url"].as_str().unwrap_or("").is_empty()).filter_map(|f| Some((f["curseforge"]["project"].as_u64()?, f["curseforge"]["file"].as_u64()?))).collect();
        let curse_urls = curseforge_urls(&curse).await;
        let mut items = Vec::new();
        for f in &files {
            let folder = f["path"].as_str().unwrap_or("").trim_start_matches("./").trim_matches('/');
            let file = f["name"].as_str().unwrap_or("");
            if file.is_empty() || file.contains(['/', '\\']) {
                continue;
            }
            let relative = if folder.is_empty() { file.to_string() } else { format!("{folder}/{file}") };
            let url = match f["url"].as_str().filter(|u| !u.is_empty()) {
                Some(u) => u.to_string(),
                None => match f["curseforge"]["file"].as_u64().and_then(|id| curse_urls.get(&id)) {
                    Some((u, _)) => u.clone(),
                    None => {
                        warnings.push(format!("{file} must be downloaded by hand"));
                        continue;
                    }
                },
            };
            let sha1 = f["sha1"].as_str().filter(|s| !s.is_empty()).map(String::from);
            items.push(DownloadItem::new(url, storage::safe_join(&game, &relative)?, sha1, f["size"].as_u64()));
        }
        reporter.phase("Downloading modpack files");
        net::download_all(items, reporter.progress(), true).await
    }
    .await;
    if let Err(e) = result {
        modpack::cleanup(&instance);
        return Err(e);
    }
    let icon = pack["art"].as_array().and_then(|a| a.iter().find(|x| x["type"] == "square").or_else(|| a.first())).and_then(|x| x["url"].as_str()).unwrap_or("").to_string();
    set_icon(&mut instance, &icon).await;
    Ok(ImportResult { instance, warnings })
}

fn atl_folder(kind: &str) -> Option<&'static str> {
    match kind {
        "mods" | "forge" | "fabric" | "dependency" => Some("mods"),
        "resourcepack" | "texturepack" => Some("resourcepacks"),
        "shaderpack" => Some("shaderpacks"),
        "root" => Some(""),
        "config" => Some("config"),
        _ => None,
    }
}

async fn install_atl(safe: &str, version: &str, reporter: &Reporter) -> Result<ImportResult> {
    if safe.is_empty() || safe.contains(['/', '\\', '.']) {
        return Err(Error::msg("Invalid ATLauncher pack"));
    }
    let packs = search_atl("").await?;
    let pack = packs.into_iter().find(|p| p.id == safe).ok_or_else(|| Error::msg("That ATLauncher pack was not found"))?;
    let version = if version.is_empty() { pack.versions.first().map(|v| v.id.clone()).unwrap_or_default() } else { version.to_string() };
    reporter.phase("Reading ATLauncher pack");
    let base = format!("{ATL_CDN}packs/{safe}/versions/{}", urlencode(&version));
    let config: Value = net::get_json(&format!("{base}/Configs.json")).await.map_err(|_| Error::msg("This ATLauncher pack version has no install config"))?;
    let minecraft = config["minecraft"].as_str().unwrap_or("").to_string();
    let meta = &config["loader"]["metadata"];
    let raw = meta["version"].as_str().or_else(|| meta["loader"].as_str()).unwrap_or("");
    let (loader, loader_version) = loader_version(config["loader"]["type"].as_str().unwrap_or(""), &minecraft, raw);
    let template = Instance {
        name: pack.name.clone(),
        minecraft,
        loader,
        loader_version,
        modpack: Some(ModpackInfo { source: "atlauncher".into(), name: pack.name.clone(), version: version.clone(), project_id: safe.into() }),
        ..Default::default()
    };
    let mut warnings = Vec::new();
    let (mut instance, game) = start(template, &mut warnings).await?;
    let result = async {
        let mods: Vec<Value> = config["mods"].as_array().cloned().unwrap_or_default().into_iter().filter(|m| m["optional"] != true && m["client"] != false).collect();
        let curse: Vec<(u64, u64)> = mods.iter().filter(|m| m["download"] == "browser").filter_map(|m| Some((m["curse_id"].as_u64()?, m["curse_file_id"].as_u64()?))).collect();
        let curse_urls = curseforge_urls(&curse).await;
        let mut items = Vec::new();
        for m in &mods {
            let name = m["name"].as_str().unwrap_or("a file");
            let Some(folder) = atl_folder(m["type"].as_str().unwrap_or("")) else {
                warnings.push(format!("Skipped {name}: its install type is not supported"));
                continue;
            };
            let file = m["file"].as_str().unwrap_or("");
            if file.is_empty() || file.contains(['/', '\\']) {
                continue;
            }
            let url = match m["download"].as_str().unwrap_or("") {
                "server" => format!("{ATL_CDN}{}", m["url"].as_str().unwrap_or("")),
                "direct" => m["url"].as_str().unwrap_or("").to_string(),
                _ => match m["curse_file_id"].as_u64().and_then(|id| curse_urls.get(&id)) {
                    Some((u, _)) => u.clone(),
                    None => {
                        warnings.push(format!("{name} must be downloaded by hand"));
                        continue;
                    }
                },
            };
            if !url.starts_with("https://") && !url.starts_with("http://") {
                continue;
            }
            let relative = if folder.is_empty() { file.to_string() } else { format!("{folder}/{file}") };
            items.push(DownloadItem::new(url, storage::safe_join(&game, &relative)?, None, m["filesize"].as_u64().filter(|s| *s > 0)));
        }
        reporter.phase("Downloading modpack files");
        net::download_all(items, reporter.progress(), false).await?;
        if config["configs"].is_object() {
            reporter.phase("Downloading configs");
            let zip = storage::cache_dir().join("packs").join(format!("atl-{safe}-configs.zip"));
            net::download_all(vec![DownloadItem::new(format!("{base}/Configs.zip"), zip.clone(), config["configs"]["sha1"].as_str().map(String::from), config["configs"]["filesize"].as_u64())], reporter.progress(), true).await?;
            let (z, g) = (zip.clone(), game.clone());
            tokio::task::spawn_blocking(move || extract_all(&z, &g)).await.map_err(|e| Error::msg(e.to_string()))??;
            let _ = std::fs::remove_file(zip);
        }
        Ok::<(), Error>(())
    }
    .await;
    if let Err(e) = result {
        modpack::cleanup(&instance);
        return Err(e);
    }
    set_icon(&mut instance, &pack.icon).await;
    Ok(ImportResult { instance, warnings })
}

fn extract_all(zip_path: &Path, dest: &Path) -> Result<usize> {
    let mut archive = zip::ZipArchive::new(std::fs::File::open(zip_path)?).map_err(|_| Error::msg("A downloaded archive is not a valid zip"))?;
    let mut count = 0;
    for i in 0..archive.len() {
        let mut entry = archive.by_index(i)?;
        let Some(enclosed) = entry.enclosed_name() else { continue };
        let relative = enclosed.to_string_lossy().replace('\\', "/");
        let target = storage::safe_join(dest, &relative)?;
        if entry.is_dir() {
            std::fs::create_dir_all(&target)?;
            continue;
        }
        if let Some(parent) = target.parent() {
            std::fs::create_dir_all(parent)?;
        }
        std::io::copy(&mut entry, &mut std::fs::File::create(&target)?)?;
        count += 1;
    }
    Ok(count)
}

fn technic_profile_dir(dir: &Path) -> Result<Value> {
    if let Ok(text) = std::fs::read_to_string(dir.join("bin").join("version.json")) {
        return serde_json::from_str(&text).map_err(|e| Error::msg(format!("Invalid bin/version.json: {e}")));
    }
    let jar = std::fs::File::open(dir.join("bin").join("modpack.jar")).map_err(|_| Error::msg("This Technic pack has no bin/modpack.jar"))?;
    let mut inner = zip::ZipArchive::new(jar).map_err(|_| Error::msg("bin/modpack.jar is not a valid jar"))?;
    let mut text = String::new();
    inner.by_name("version.json").map_err(|_| Error::msg("This Technic pack has no Minecraft version information"))?.read_to_string(&mut text)?;
    serde_json::from_str(&text).map_err(|e| Error::msg(format!("Invalid version.json in modpack.jar: {e}")))
}

async fn install_technic(slug: &str, reporter: &Reporter) -> Result<ImportResult> {
    reporter.phase("Reading Technic pack");
    let pack: Value = net::get_json(&format!("{TECHNIC_API}/modpack/{}?build=999", urlencode(slug))).await.map_err(|_| Error::msg("That Technic pack was not found"))?;
    let name = pack["displayName"].as_str().unwrap_or(slug).to_string();
    let icon = pack["icon"]["url"].as_str().unwrap_or("").to_string();
    let stage = storage::cache_dir().join("packs").join(format!("technic-{}", slug.replace(['/', '\\', '.'], "_")));
    let _ = std::fs::remove_dir_all(&stage);
    std::fs::create_dir_all(&stage)?;
    if let Some(url) = pack["url"].as_str().filter(|u| u.starts_with("http")) {
        reporter.phase("Downloading Technic pack");
        let zip = stage.with_extension("zip");
        net::download_all(vec![DownloadItem::new(url.to_string(), zip.clone(), None, None)], reporter.progress(), false).await?;
        let (z, s) = (zip.clone(), stage.clone());
        tokio::task::spawn_blocking(move || extract_all(&z, &s)).await.map_err(|e| Error::msg(e.to_string()))??;
        let _ = std::fs::remove_file(zip);
    } else if let Some(solder) = pack["solder"].as_str().filter(|u| u.starts_with("http")) {
        let solder = solder.trim_end_matches('/');
        let pack_name = pack["name"].as_str().unwrap_or(slug);
        let info: Value = net::get_json(&format!("{solder}/modpack/{pack_name}")).await?;
        let build = info["recommended"].as_str().or_else(|| info["latest"].as_str()).ok_or_else(|| Error::msg("This Technic pack has no builds"))?;
        let manifest: Value = net::get_json(&format!("{solder}/modpack/{pack_name}/{build}")).await?;
        let mods = manifest["mods"].as_array().cloned().unwrap_or_default();
        let parts = stage.with_extension("parts");
        let _ = std::fs::remove_dir_all(&parts);
        let items: Vec<DownloadItem> = mods
            .iter()
            .enumerate()
            .filter_map(|(i, m)| Some(DownloadItem::new(m["url"].as_str()?.to_string(), parts.join(format!("{i}.zip")), None, m["filesize"].as_u64().filter(|s| *s > 0))))
            .collect();
        reporter.phase("Downloading Technic pack");
        net::download_all(items, reporter.progress(), false).await?;
        let (p, s) = (parts.clone(), stage.clone());
        tokio::task::spawn_blocking(move || {
            for entry in std::fs::read_dir(&p)?.flatten() {
                extract_all(&entry.path(), &s)?;
            }
            Ok::<(), Error>(())
        })
        .await
        .map_err(|e| Error::msg(e.to_string()))??;
        let _ = std::fs::remove_dir_all(parts);
    } else {
        return Err(Error::msg("This Technic pack has no download"));
    }
    let profile = technic_profile_dir(&stage)?;
    let mut template = modpack::technic_template(&profile, &name).await?;
    if let Some(info) = template.modpack.as_mut() {
        info.project_id = slug.into();
    }
    let mut warnings = Vec::new();
    let (mut instance, game) = start(template, &mut warnings).await?;
    let (s, g) = (stage.clone(), game.clone());
    let copied = tokio::task::spawn_blocking(move || modpack::copy_tree(&s, &g, &|r: &str| r == "bin" || r.starts_with("bin/"))).await.map_err(|e| Error::msg(e.to_string()))?;
    let _ = std::fs::remove_dir_all(&stage);
    if let Err(e) = copied {
        modpack::cleanup(&instance);
        return Err(e);
    }
    set_icon(&mut instance, &icon).await;
    Ok(ImportResult { instance, warnings })
}

async fn install_legacy(dir: &str, version: &str, reporter: &Reporter) -> Result<ImportResult> {
    let packs = legacy_packs().await?;
    let pack = packs.into_iter().find(|p| p.get("dir").map(String::as_str) == Some(dir)).ok_or_else(|| Error::msg("That Legacy FTB pack was not found"))?;
    let get = |k: &str| pack.get(k).cloned().unwrap_or_default();
    let version = if version.is_empty() { get("version") } else { version.to_string() };
    let url = format!("{LEGACY_FTB}/modpacks/{}/{}/{}", get("dir"), version.replace('.', "_"), get("url"));
    let zip = storage::cache_dir().join("packs").join(format!("legacyftb-{}-{}.zip", get("dir"), version.replace('.', "_")));
    reporter.phase("Downloading Legacy FTB pack");
    net::download_all(vec![DownloadItem::new(url, zip.clone(), None, None)], reporter.progress(), false).await?;
    let (pack_json, jar_forge): (Value, Option<String>) = {
        let mut archive = zip::ZipArchive::new(std::fs::File::open(&zip)?).map_err(|_| Error::msg("The Legacy FTB download is not a valid zip"))?;
        let mut text = String::new();
        if let Ok(mut entry) = archive.by_name("minecraft/pack.json") {
            entry.read_to_string(&mut text)?;
        }
        let mut forge_zip = Vec::new();
        if let Ok(mut entry) = archive.by_name("instMods/MinecraftForge.zip") {
            entry.read_to_end(&mut forge_zip)?;
        }
        (serde_json::from_str(&text).unwrap_or_default(), forge_properties(&forge_zip))
    };
    let minecraft = get("mcVersion");
    let libraries: Vec<String> = pack_json["libraries"].as_array().map(|a| a.iter().filter_map(|l| l["name"].as_str().map(String::from)).collect()).unwrap_or_default();
    let mut forge = libraries.iter().find_map(|l| l.strip_prefix("net.minecraftforge:forge:").or_else(|| l.strip_prefix("net.minecraftforge:minecraftforge:"))).map(|v| v.split(':').next().unwrap_or(v).to_string());
    if forge.is_none() {
        if let Some(build) = jar_forge {
            let listed = crate::minecraft::loaders::list("forge", &minecraft).await.unwrap_or_default();
            forge = Some(listed.into_iter().map(|v| v.version).find(|v| v.contains(&build)).unwrap_or(build));
        }
    }
    let (loader, loader_version) = match forge {
        Some(v) => loader_version("forge", &minecraft, &v),
        None => ("vanilla".into(), String::new()),
    };
    let template = Instance {
        name: get("name"),
        minecraft,
        loader,
        loader_version,
        modpack: Some(ModpackInfo { source: "legacyftb".into(), name: get("name"), version: version.clone(), project_id: get("dir") }),
        ..Default::default()
    };
    let mut warnings = Vec::new();
    let (mut instance, game) = start(template, &mut warnings).await?;
    reporter.phase("Copying pack files");
    let (z, g) = (zip.clone(), game.clone());
    let extracted = tokio::task::spawn_blocking(move || {
        let mut archive = zip::ZipArchive::new(std::fs::File::open(&z)?).map_err(|_| Error::msg("The Legacy FTB download is not a valid zip"))?;
        for i in 0..archive.len() {
            let mut entry = archive.by_index(i)?;
            let Some(enclosed) = entry.enclosed_name() else { continue };
            let name = enclosed.to_string_lossy().replace('\\', "/");
            let Some(relative) = name.strip_prefix("minecraft/").or_else(|| name.strip_prefix(".minecraft/")) else { continue };
            if relative.is_empty() || relative == "pack.json" {
                continue;
            }
            let target = storage::safe_join(&g, relative)?;
            if entry.is_dir() {
                std::fs::create_dir_all(&target)?;
                continue;
            }
            if let Some(parent) = target.parent() {
                std::fs::create_dir_all(parent)?;
            }
            std::io::copy(&mut entry, &mut std::fs::File::create(&target)?)?;
        }
        Ok::<(), Error>(())
    })
    .await
    .map_err(|e| Error::msg(e.to_string()))?;
    let _ = std::fs::remove_file(&zip);
    if let Err(e) = extracted {
        modpack::cleanup(&instance);
        return Err(e);
    }
    let icon = if get("logo").is_empty() { String::new() } else { format!("{LEGACY_FTB}/static/{}", get("logo")) };
    set_icon(&mut instance, &icon).await;
    Ok(ImportResult { instance, warnings })
}

fn forge_properties(bytes: &[u8]) -> Option<String> {
    if bytes.is_empty() {
        return None;
    }
    let mut archive = zip::ZipArchive::new(std::io::Cursor::new(bytes)).ok()?;
    let mut text = String::new();
    archive.by_name("forgeversion.properties").ok()?.read_to_string(&mut text).ok()?;
    let value = |key: &str| text.lines().find_map(|l| l.strip_prefix(key).and_then(|r| r.trim_start().strip_prefix('=')).map(|v| v.trim().to_string()));
    Some(format!("{}.{}.{}.{}", value("forge.major.number")?, value("forge.minor.number")?, value("forge.revision.number")?, value("forge.build.number")?))
}

pub async fn install(platform: &str, id: &str, version: &str, reporter: &Reporter) -> Result<ImportResult> {
    match platform {
        "ftb" => install_ftb(id, version, reporter).await,
        "atlauncher" => install_atl(id, version, reporter).await,
        "technic" => install_technic(id, reporter).await,
        "legacyftb" => install_legacy(id, version, reporter).await,
        other => Err(Error::msg(format!("Unknown modpack platform: {other}"))),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parses_legacy_xml() {
        let xml = r#"<modpacks><modpack author="The FTB Team" dir="FTBAcademy" name="FTB &amp; Academy" mcVersion="1.12.2" version="1.1.0" oldVersions="1.1.0;1.0.0" url="FTBAcademy.zip" logo="A.png" description="Hi&lt;br&gt;there"></modpack><modpack dir="B" name="B" version="2"/></modpacks>"#;
        let packs = parse_legacy_xml(xml);
        assert_eq!(packs.len(), 2);
        assert_eq!(packs[0]["name"], "FTB & Academy");
        let hit = legacy_hit(&packs[0]);
        assert_eq!(hit.versions.iter().map(|v| v.id.as_str()).collect::<Vec<_>>(), vec!["1.1.0", "1.0.0"]);
        assert_eq!(hit.summary, "Hi there");
        assert_eq!(hit.icon, "https://dist.creeper.host/FTB2/static/A.png");
    }

    #[tokio::test]
    #[ignore]
    async fn live_search() {
        std::env::set_var("ZIP_DATA_DIR", std::env::temp_dir().join("zip-platforms-test"));
        storage::init_root().unwrap();
        storage::load_settings();
        for platform in ["ftb", "atlauncher", "technic", "legacyftb"] {
            let hits = search(platform, "").await.unwrap();
            assert!(!hits.is_empty(), "{platform}");
            println!("{platform}: {} packs, first {} ({} versions, mc {})", hits.len(), hits[0].name, hits[0].versions.len(), hits[0].versions.first().map(|v| v.minecraft.as_str()).unwrap_or(""));
        }
        println!("ftb skies: {}", search("ftb", "skies").await.unwrap().len());
    }

    #[tokio::test]
    #[ignore]
    async fn live_install() {
        std::env::set_var("ZIP_DATA_DIR", std::env::temp_dir().join("zip-platforms-test"));
        storage::init_root().unwrap();
        storage::load_settings();
        let (platform, id) = std::env::var("ZIP_PACK").ok().and_then(|v| v.split_once(':').map(|(a, b)| (a.to_string(), b.to_string()))).unwrap_or(("atlauncher".into(), "Lithium".into()));
        let reporter = Reporter::silent("test");
        let result = install(&platform, &id, "", &reporter).await.unwrap();
        let game = instances::game_dir(&result.instance).unwrap();
        let mods = std::fs::read_dir(game.join("mods")).map(|d| d.count()).unwrap_or(0);
        println!("{} {} {} {} · {mods} mods · warnings {:?}", result.instance.name, result.instance.minecraft, result.instance.loader, result.instance.loader_version, result.warnings);
        assert!(!result.instance.minecraft.is_empty());
    }

    #[test]
    fn loader_and_helpers() {
        assert_eq!(loader_version("forge", "1.12.2", "14.23.5.2860"), ("forge".into(), "1.12.2-14.23.5.2860".into()));
        assert_eq!(loader_version("neoforge", "1.21.1", "21.1.83"), ("neoforge".into(), "21.1.83".into()));
        assert_eq!(loader_version("none", "1.21.1", ""), ("vanilla".into(), String::new()));
        assert_eq!(urlencode("a b&c"), "a%20b%26c");
        assert_eq!(atl_folder("mods"), Some("mods"));
        assert_eq!(atl_folder("extract"), None);
        assert!(matches("", &["x"]) && matches("SKIES", &["FTB Skies"]) && !matches("zz", &["FTB"]));
    }
}
