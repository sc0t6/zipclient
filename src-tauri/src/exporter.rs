use crate::content::{self, InstalledFile};
use crate::error::{Error, Result};
use crate::instances::{self, Instance};
use crate::minecraft::loaders;
use crate::net;
use serde_json::json;
use sha1::{Digest, Sha1};
use sha2::Sha512;
use std::collections::{HashMap, HashSet};
use std::io::{Read, Write};
use std::path::{Path, PathBuf};

const KINDS: [(&str, &str); 3] = [("mod", "Mods"), ("resourcepack", "Resource packs"), ("shader", "Shaders")];
const ALWAYS_SKIP: [&str; 6] = ["logs", "crash-reports", "natives", ".zip-content-cache", ".zip-content.json", "screenshots"];
const PACK_SKIP: [&str; 15] = [
    "saves",
    "usercache.json",
    "usernamecache.json",
    "servers.dat",
    "servers.dat_old",
    "mods/zipclient.jar",
    ".fabric",
    ".mixin.out",
    ".cache",
    ".zip-client-state.json",
    "command_history.txt",
    "realms_persistence.json",
    "downloads",
    "debug",
    "data",
];
const MODRINTH: &str = "https://api.modrinth.com/v2";

type Writer = zip::ZipWriter<std::fs::File>;

fn options() -> zip::write::SimpleFileOptions {
    zip::write::SimpleFileOptions::default().compression_method(zip::CompressionMethod::Deflated).large_file(true)
}

fn add_bytes(writer: &mut Writer, name: &str, bytes: &[u8]) -> Result<()> {
    writer.start_file(name, options())?;
    writer.write_all(bytes)?;
    Ok(())
}

fn add_file(writer: &mut Writer, name: &str, path: &Path) -> Result<()> {
    writer.start_file(name, options())?;
    std::io::copy(&mut std::fs::File::open(path)?, writer)?;
    Ok(())
}

fn add_tree(writer: &mut Writer, base: &Path, current: &Path, prefix: &str, skip: &dyn Fn(&str) -> bool) -> Result<()> {
    for entry in std::fs::read_dir(current)?.flatten() {
        let path = entry.path();
        let relative = path.strip_prefix(base).map_err(|_| Error::msg("Path error"))?.to_string_lossy().replace('\\', "/");
        if skip(&relative) {
            continue;
        }
        if entry.file_type()?.is_dir() {
            add_tree(writer, base, &path, prefix, skip)?;
        } else {
            add_file(writer, &format!("{prefix}{relative}"), &path)?;
        }
    }
    Ok(())
}

fn skipped(relative: &str, extra: &[&str], taken: &HashSet<String>) -> bool {
    ALWAYS_SKIP.iter().chain(extra.iter()).any(|s| relative == *s) || taken.contains(relative) || relative.ends_with(".disabled")
}

fn hashes(path: &Path) -> Result<(String, String)> {
    let mut file = std::fs::File::open(path)?;
    let (mut a, mut b) = (Sha1::new(), Sha512::new());
    let mut buffer = vec![0u8; 64 * 1024];
    loop {
        let read = file.read(&mut buffer)?;
        if read == 0 {
            break;
        }
        a.update(&buffer[..read]);
        b.update(&buffer[..read]);
    }
    Ok((hex::encode(a.finalize()), hex::encode(b.finalize())))
}

fn loader_number(instance: &Instance) -> String {
    let v = &instance.loader_version;
    match instance.loader.as_str() {
        "forge" => v.strip_prefix(&format!("{}-", instance.minecraft)).unwrap_or(v).to_string(),
        "neoforge" => v.strip_prefix("1.20.1-").unwrap_or(v).to_string(),
        _ => v.clone(),
    }
}

fn finish(writer: Writer, part: &Path, target: &Path) -> Result<()> {
    writer.finish()?;
    std::fs::rename(part, target)?;
    Ok(())
}

async fn installed(instance: &Instance) -> Result<Vec<(String, Vec<InstalledFile>)>> {
    let mut out = Vec::new();
    for (kind, _) in KINDS {
        out.push((kind.to_string(), content::list_installed(&instance.id, kind, false).await.unwrap_or_default()));
    }
    Ok(out)
}

fn page_url(f: &InstalledFile) -> String {
    match f.source.as_str() {
        "modrinth" if !f.project_id.is_empty() => format!("https://modrinth.com/project/{}", f.project_id),
        "curseforge" if !f.project_id.is_empty() => format!("https://www.curseforge.com/projects/{}", f.project_id),
        _ => String::new(),
    }
}

fn loader_label(instance: &Instance) -> String {
    if instance.loader == "vanilla" {
        return "Vanilla".into();
    }
    let name = match instance.loader.as_str() {
        "fabric" if loaders::legacy_fabric(&instance.minecraft) => "Legacy Fabric",
        "fabric" => "Fabric",
        "forge" => "Forge",
        "neoforge" => "NeoForge",
        "quilt" => "Quilt",
        "liteloader" => "LiteLoader",
        other => other,
    };
    format!("{name} {}", loader_number(instance))
}

fn escape(text: &str) -> String {
    text.replace('&', "&amp;").replace('<', "&lt;").replace('>', "&gt;").replace('"', "&quot;")
}

fn list_text(instance: &Instance, groups: &[(String, Vec<InstalledFile>)], format: &str) -> Result<Vec<u8>> {
    let label = |kind: &str| KINDS.iter().find(|(k, _)| *k == kind).map(|(_, l)| *l).unwrap_or("Files");
    let enabled = |files: &Vec<InstalledFile>| files.iter().filter(|f| f.enabled).cloned().collect::<Vec<_>>();
    let heading = format!("Minecraft {} · {}", instance.minecraft, loader_label(instance));
    let text = match format {
        "json" => {
            let mut root = json!({ "name": instance.name, "minecraft": instance.minecraft, "loader": instance.loader, "loaderVersion": loader_number(instance) });
            for (kind, files) in groups {
                root[format!("{kind}s")] = enabled(files)
                    .iter()
                    .map(|f| json!({ "name": f.title, "version": f.version, "file": f.file_name, "source": f.source, "projectId": f.project_id, "versionId": f.version_id, "url": page_url(f) }))
                    .collect();
            }
            serde_json::to_string_pretty(&root)?
        }
        "markdown" => {
            let mut out = format!("# {}\n\n{heading}\n", instance.name);
            for (kind, files) in groups {
                let files = enabled(files);
                if files.is_empty() {
                    continue;
                }
                out += &format!("\n## {} ({})\n\n", label(kind), files.len());
                for f in files {
                    let url = page_url(&f);
                    let name = if url.is_empty() { f.title.clone() } else { format!("[{}]({url})", f.title) };
                    out += &if f.version.is_empty() { format!("- {name}\n") } else { format!("- {name} `{}`\n", f.version) };
                }
            }
            out
        }
        "html" => {
            let mut out = format!(
                "<!doctype html>\n<html>\n<head>\n<meta charset=\"utf-8\">\n<title>{0}</title>\n<style>body{{font-family:system-ui,sans-serif;max-width:760px;margin:40px auto;padding:0 16px;line-height:1.5}}li span{{color:#666}}</style>\n</head>\n<body>\n<h1>{0}</h1>\n<p>{1}</p>\n",
                escape(&instance.name),
                escape(&heading)
            );
            for (kind, files) in groups {
                let files = enabled(files);
                if files.is_empty() {
                    continue;
                }
                out += &format!("<h2>{} ({})</h2>\n<ul>\n", label(kind), files.len());
                for f in files {
                    let url = page_url(&f);
                    let name = if url.is_empty() { escape(&f.title) } else { format!("<a href=\"{}\">{}</a>", escape(&url), escape(&f.title)) };
                    out += &format!("<li>{name} <span>{}</span></li>\n", escape(&f.version));
                }
                out += "</ul>\n";
            }
            out + "</body>\n</html>\n"
        }
        _ => {
            let mut out = format!("{}\n{heading}\n", instance.name);
            for (kind, files) in groups {
                let files = enabled(files);
                if files.is_empty() {
                    continue;
                }
                out += &format!("\n{} ({})\n", label(kind), files.len());
                for f in files {
                    out += &if f.version.is_empty() { format!("{}\n", f.title) } else { format!("{} {}\n", f.title, f.version) };
                }
            }
            out
        }
    };
    Ok(text.into_bytes())
}

fn prism_components(instance: &Instance) -> Vec<serde_json::Value> {
    let mc = &instance.minecraft;
    let v = loader_number(instance);
    let mut out = vec![json!({ "uid": "net.minecraft", "version": mc, "important": true })];
    match instance.loader.as_str() {
        "fabric" if loaders::legacy_fabric(mc) => {
            out.push(json!({ "uid": "net.legacyfabric.intermediary", "version": mc }));
            out.push(json!({ "uid": "net.fabricmc.fabric-loader", "version": v }));
        }
        "fabric" => {
            out.push(json!({ "uid": "net.fabricmc.intermediary", "version": mc }));
            out.push(json!({ "uid": "net.fabricmc.fabric-loader", "version": v }));
        }
        "quilt" => {
            out.push(json!({ "uid": "net.fabricmc.intermediary", "version": mc }));
            out.push(json!({ "uid": "org.quiltmc.quilt-loader", "version": v }));
        }
        "forge" => out.push(json!({ "uid": "net.minecraftforge", "version": v })),
        "neoforge" => out.push(json!({ "uid": "net.neoforged", "version": v })),
        "liteloader" => out.push(json!({ "uid": "com.mumfrey.liteloader", "version": v })),
        _ => {}
    }
    out
}

fn prism_cfg(instance: &Instance, icon_key: &str) -> String {
    let mut lines = vec!["[General]".to_string(), "ConfigVersion=1.2".into(), "InstanceType=OneSix".into(), format!("name={}", instance.name), format!("iconKey={icon_key}")];
    if instance.memory_max > 0 {
        lines.push("OverrideMemory=true".into());
        lines.push(format!("MaxMemAlloc={}", instance.memory_max));
        lines.push(format!("MinMemAlloc={}", instance.memory_min.max(512).min(instance.memory_max)));
    }
    if !instance.jvm_args.trim().is_empty() {
        lines.push("OverrideJavaArgs=true".into());
        lines.push(format!("JvmArgs={}", instance.jvm_args.trim()));
    }
    lines.join("\n") + "\n"
}

fn onesix(instance: &Instance, game: &Path, target: &Path) -> Result<()> {
    let part = target.with_extension("part");
    let mut writer = zip::ZipWriter::new(std::fs::File::create(&part)?);
    let icon = instances::dir(&instance.id)?.join("icon.png");
    let icon_key = if icon.is_file() { format!("zip_{}", instance.id) } else { "default".into() };
    add_bytes(&mut writer, "instance.cfg", prism_cfg(instance, &icon_key).as_bytes())?;
    add_bytes(&mut writer, "mmc-pack.json", &serde_json::to_vec_pretty(&json!({ "formatVersion": 1, "components": prism_components(instance) }))?)?;
    if icon.is_file() {
        add_file(&mut writer, &format!("{icon_key}.png"), &icon)?;
    }
    if game.is_dir() {
        add_tree(&mut writer, game, game, ".minecraft/", &|r| ALWAYS_SKIP.contains(&r))?;
    }
    finish(writer, &part, target)
}

async fn modrinth_lookup(sha1s: &[String]) -> HashMap<String, serde_json::Value> {
    if sha1s.is_empty() {
        return HashMap::new();
    }
    let response = net::client().post(format!("{MODRINTH}/version_files")).json(&json!({ "hashes": sha1s, "algorithm": "sha1" })).send().await;
    let Ok(response) = response else { return HashMap::new() };
    response.json::<HashMap<String, serde_json::Value>>().await.unwrap_or_default()
}

async fn mrpack(instance: &Instance, game: &Path, groups: &[(String, Vec<InstalledFile>)], target: &Path) -> Result<Vec<String>> {
    if instance.loader == "liteloader" {
        return Err(Error::msg("Modrinth packs cannot use LiteLoader. Export as OneSix or Zip instead."));
    }
    let mut local = Vec::new();
    for (_, files) in groups {
        for f in files.iter().filter(|f| f.enabled && f.path != "mods/zipclient.jar") {
            let path = game.join(&f.path);
            let p = path.clone();
            let (sha1, sha512) = tokio::task::spawn_blocking(move || hashes(&p)).await.map_err(|e| Error::msg(e.to_string()))??;
            local.push((f.path.clone(), path, sha1, sha512));
        }
    }
    let found = modrinth_lookup(&local.iter().map(|(_, _, s, _)| s.clone()).collect::<Vec<_>>()).await;
    let mut entries = Vec::new();
    let mut taken = HashSet::new();
    for (relative, path, sha1, sha512) in &local {
        let Some(version) = found.get(sha1) else { continue };
        let Some(file) = version["files"].as_array().and_then(|files| files.iter().find(|x| x["hashes"]["sha1"].as_str() == Some(sha1))) else { continue };
        let Some(url) = file["url"].as_str() else { continue };
        entries.push(json!({
            "path": relative,
            "hashes": { "sha1": sha1, "sha512": file["hashes"]["sha512"].as_str().unwrap_or(sha512) },
            "downloads": [url],
            "fileSize": std::fs::metadata(path).map(|m| m.len()).unwrap_or(0),
        }));
        taken.insert(relative.clone());
    }
    let mut deps = json!({ "minecraft": instance.minecraft });
    let v = loader_number(instance);
    match instance.loader.as_str() {
        "fabric" => deps["fabric-loader"] = json!(v),
        "quilt" => deps["quilt-loader"] = json!(v),
        "forge" => deps["forge"] = json!(v),
        "neoforge" => deps["neoforge"] = json!(v),
        _ => {}
    }
    let index = json!({ "formatVersion": 1, "game": "minecraft", "versionId": "1.0.0", "name": instance.name, "files": entries, "dependencies": deps });
    let notes = vec![format!("{} files link to Modrinth, {} more are inside the pack", taken.len(), local.len() - taken.len())];
    let (game, target, instance_id) = (game.to_path_buf(), target.to_path_buf(), instance.id.clone());
    tokio::task::spawn_blocking(move || {
        let part = target.with_extension("part");
        let mut writer = zip::ZipWriter::new(std::fs::File::create(&part)?);
        add_bytes(&mut writer, "modrinth.index.json", &serde_json::to_vec_pretty(&index)?)?;
        if let Ok(icon) = instances::dir(&instance_id).map(|d| d.join("icon.png")) {
            if icon.is_file() {
                add_file(&mut writer, "icon.png", &icon)?;
            }
        }
        if game.is_dir() {
            add_tree(&mut writer, &game, &game, "overrides/", &|r| skipped(r, &PACK_SKIP, &taken))?;
        }
        finish(writer, &part, &target)
    })
    .await
    .map_err(|e| Error::msg(e.to_string()))??;
    Ok(notes)
}

fn curseforge(instance: &Instance, game: &Path, groups: &[(String, Vec<InstalledFile>)], target: &Path) -> Result<Vec<String>> {
    let id = match instance.loader.as_str() {
        "vanilla" => None,
        "forge" | "neoforge" | "fabric" | "quilt" => Some(format!("{}-{}", instance.loader, loader_number(instance))),
        _ => return Err(Error::msg("CurseForge packs cannot use this loader. Export as OneSix or Zip instead.")),
    };
    let mut files = Vec::new();
    let mut taken = HashSet::new();
    let mut list = String::from("<ul>\n");
    for (_, group) in groups {
        for f in group.iter().filter(|f| f.enabled && f.source == "curseforge") {
            let (Ok(project), Ok(file)) = (f.project_id.parse::<u64>(), f.version_id.parse::<u64>()) else { continue };
            files.push(json!({ "projectID": project, "fileID": file, "required": true }));
            taken.insert(f.path.clone());
            list += &format!("<li><a href=\"{}\">{}</a></li>\n", escape(&page_url(f)), escape(&f.title));
        }
    }
    list += "</ul>\n";
    let manifest = json!({
        "minecraft": { "version": instance.minecraft, "modLoaders": id.map(|id| vec![json!({ "id": id, "primary": true })]).unwrap_or_default() },
        "manifestType": "minecraftModpack",
        "manifestVersion": 1,
        "name": instance.name,
        "version": "1.0.0",
        "author": "",
        "files": files,
        "overrides": "overrides",
    });
    let part = target.with_extension("part");
    let mut writer = zip::ZipWriter::new(std::fs::File::create(&part)?);
    add_bytes(&mut writer, "manifest.json", &serde_json::to_vec_pretty(&manifest)?)?;
    add_bytes(&mut writer, "modlist.html", list.as_bytes())?;
    if game.is_dir() {
        add_tree(&mut writer, game, game, "overrides/", &|r| skipped(r, &PACK_SKIP, &taken))?;
    }
    finish(writer, &part, target)?;
    let total: usize = groups.iter().map(|(_, g)| g.iter().filter(|f| f.enabled).count()).sum();
    Ok(vec![format!("{} files link to CurseForge, {} more are inside the pack", taken.len(), total.saturating_sub(taken.len()))])
}

pub async fn export(id: &str, format: &str, target: &Path) -> Result<Vec<String>> {
    let instance = instances::get(id)?;
    let game = instances::game_dir(&instance)?;
    let target: PathBuf = target.to_path_buf();
    match format {
        "zip" => {
            let id = id.to_string();
            tokio::task::spawn_blocking(move || instances::export(&id, &target)).await.map_err(|e| Error::msg(e.to_string()))??;
            Ok(Vec::new())
        }
        "onesix" => {
            tokio::task::spawn_blocking(move || onesix(&instance, &game, &target)).await.map_err(|e| Error::msg(e.to_string()))??;
            Ok(Vec::new())
        }
        "modrinth" => {
            let groups = installed(&instance).await?;
            mrpack(&instance, &game, &groups, &target).await
        }
        "curseforge" => {
            let groups = installed(&instance).await?;
            tokio::task::spawn_blocking(move || curseforge(&instance, &game, &groups, &target)).await.map_err(|e| Error::msg(e.to_string()))?
        }
        "text" | "markdown" | "json" | "html" => {
            let groups = installed(&instance).await?;
            std::fs::write(&target, list_text(&instance, &groups, format)?)?;
            Ok(Vec::new())
        }
        other => Err(Error::msg(format!("Unknown export format: {other}"))),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn instance(loader: &str, mc: &str, v: &str) -> Instance {
        Instance { name: "Pack <1>".into(), minecraft: mc.into(), loader: loader.into(), loader_version: v.into(), ..Default::default() }
    }

    fn file(title: &str, source: &str, project: &str) -> InstalledFile {
        InstalledFile {
            path: format!("mods/{title}.jar"),
            file_name: format!("{title}.jar"),
            kind: "mod".into(),
            enabled: true,
            size: 1,
            title: title.into(),
            version: "1.0".into(),
            project_id: project.into(),
            version_id: "9".into(),
            source: source.into(),
            icon_url: String::new(),
        }
    }

    #[test]
    fn loader_numbers_and_components() {
        assert_eq!(loader_number(&instance("forge", "1.20.1", "1.20.1-47.2.0")), "47.2.0");
        assert_eq!(loader_number(&instance("neoforge", "1.20.1", "1.20.1-47.1.106")), "47.1.106");
        let comps = prism_components(&instance("forge", "1.20.1", "1.20.1-47.2.0"));
        assert_eq!(crate::modpack::loader_from_prism(&comps), ("1.20.1".into(), "forge".into(), "1.20.1-47.2.0".into()));
        let comps = prism_components(&instance("fabric", "1.8.9", "0.16.9"));
        assert_eq!(comps[1]["uid"], "net.legacyfabric.intermediary");
        assert_eq!(crate::modpack::loader_from_prism(&comps).1, "fabric");
    }

    #[tokio::test]
    #[ignore]
    async fn live_export_all() {
        crate::storage::init_root().unwrap();
        crate::storage::load_settings();
        let id = std::env::var("ZIP_EXPORT_ID").unwrap_or_else(|_| "zipclient-26-3".into());
        let out = std::env::temp_dir().join("zip-export-test");
        std::fs::create_dir_all(&out).unwrap();
        for (format, ext) in [("zip", "zip"), ("onesix", "zip"), ("modrinth", "mrpack"), ("curseforge", "zip"), ("text", "txt"), ("markdown", "md"), ("json", "json"), ("html", "html")] {
            let target = out.join(format!("export-{format}.{ext}"));
            let notes = export(&id, format, &target).await.unwrap();
            println!("{format}: {} bytes {:?}", std::fs::metadata(&target).unwrap().len(), notes);
        }
    }

    #[test]
    fn mod_lists() {
        let groups = vec![("mod".to_string(), vec![file("Sodium", "modrinth", "AANobbMI"), file("Local", "local", "")])];
        let i = instance("fabric", "1.21.1", "0.16.9");
        let md = String::from_utf8(list_text(&i, &groups, "markdown").unwrap()).unwrap();
        assert!(md.contains("- [Sodium](https://modrinth.com/project/AANobbMI) `1.0`"));
        assert!(md.contains("- Local `1.0`"));
        let html = String::from_utf8(list_text(&i, &groups, "html").unwrap()).unwrap();
        assert!(html.contains("<title>Pack &lt;1&gt;</title>"));
        let json: serde_json::Value = serde_json::from_slice(&list_text(&i, &groups, "json").unwrap()).unwrap();
        assert_eq!(json["mods"].as_array().unwrap().len(), 2);
        let text = String::from_utf8(list_text(&i, &groups, "text").unwrap()).unwrap();
        assert!(text.contains("Mods (2)\nSodium 1.0\nLocal 1.0\n"));
    }
}
