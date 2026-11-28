use crate::error::{Error, Result};
use crate::storage;
use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};
use std::io::Read;
use std::path::{Path, PathBuf};

pub const FABRIC_API: &str = "P7dR8mSH";
const STATE_NAME: &str = ".zip-client-state.json";
const TARGET: &str = "mods/zipclient.jar";

const JARS: &[(&str, &[u8])] = &[
    ("1.21.1", include_bytes!("../zipclient/1.21.1.jar")),
    ("1.21.4", include_bytes!("../zipclient/1.21.4.jar")),
    ("1.21.8", include_bytes!("../zipclient/1.21.8.jar")),
    ("1.21.10", include_bytes!("../zipclient/1.21.10.jar")),
    ("1.21.11", include_bytes!("../zipclient/1.21.11.jar")),
    ("26.1.2", include_bytes!("../zipclient/26.1.2.jar")),
    ("26.2", include_bytes!("../zipclient/26.2.jar")),
    ("26.3", include_bytes!("../zipclient/26.3.jar")),
];

#[derive(Serialize, Clone, Debug)]
#[serde(rename_all = "camelCase")]
pub struct ZipClientStatus {
    pub available: bool,
    pub label: String,
}

#[derive(Serialize, Deserialize, Default)]
struct InstanceState {
    version: String,
    files: Vec<String>,
}

fn jar(minecraft: &str, loader: &str) -> Option<&'static [u8]> {
    if loader != "fabric" {
        return None;
    }
    JARS.iter().find(|(v, _)| *v == minecraft).map(|(_, bytes)| *bytes)
}

pub fn status_for(minecraft: &str, loader: &str) -> ZipClientStatus {
    let label = if jar(minecraft, loader).is_some() {
        "Zip Client is ready for this version".into()
    } else if JARS.iter().any(|(v, _)| *v == minecraft) {
        "Zip Client needs Fabric".into()
    } else {
        format!("Zip Client is not out for {minecraft} yet")
    };
    ZipClientStatus { available: jar(minecraft, loader).is_some(), label }
}

fn mod_id(path: &Path) -> Option<String> {
    let mut archive = zip::ZipArchive::new(std::fs::File::open(path).ok()?).ok()?;
    let mut text = String::new();
    archive.by_name("fabric.mod.json").ok()?.read_to_string(&mut text).ok()?;
    serde_json::from_str::<serde_json::Value>(&text).ok()?["id"].as_str().map(String::from)
}

fn jars_with(game_dir: &Path, id: &str) -> Vec<PathBuf> {
    let Ok(entries) = std::fs::read_dir(game_dir.join("mods")) else { return Vec::new() };
    entries.flatten().map(|e| e.path()).filter(|p| p.extension().is_some_and(|x| x == "jar") && mod_id(p).as_deref() == Some(id)).collect()
}

pub fn has_fabric_api(game_dir: &Path) -> bool {
    !jars_with(game_dir, "fabric-api").is_empty()
}

fn remove_tracked(game_dir: &Path) -> Result<()> {
    let state_path = game_dir.join(STATE_NAME);
    let Some(state) = storage::read_json::<InstanceState>(&state_path)? else { return Ok(()) };
    for target in &state.files {
        let path = storage::safe_join(game_dir, target)?;
        if path.is_file() {
            std::fs::remove_file(path)?;
        }
    }
    std::fs::remove_file(state_path)?;
    Ok(())
}

fn install(game_dir: &Path, bytes: Option<&[u8]>) -> Result<()> {
    let Some(bytes) = bytes else { return remove_tracked(game_dir) };
    let hash = hex::encode(Sha256::digest(bytes));
    let state_path = game_dir.join(STATE_NAME);
    let target = game_dir.join(TARGET);
    let current: InstanceState = storage::read_json(&state_path)?.unwrap_or_default();
    if current.version == hash && target.is_file() {
        return Ok(());
    }
    remove_tracked(game_dir)?;
    for copy in jars_with(game_dir, "zipclient") {
        std::fs::remove_file(copy)?;
    }
    if target.exists() {
        return Err(Error::msg(format!("{TARGET} already exists and is not managed by Zip Client")));
    }
    if let Some(parent) = target.parent() {
        std::fs::create_dir_all(parent)?;
    }
    std::fs::write(&target, bytes)?;
    storage::write_json(&state_path, &InstanceState { version: hash, files: vec![TARGET.into()] })
}

pub fn apply(game_dir: &Path, enabled: bool, minecraft: &str, loader: &str) -> Result<()> {
    install(game_dir, jar(minecraft, loader).filter(|_| enabled))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn status_needs_fabric_and_a_supported_version() {
        assert!(status_for("1.21.11", "fabric").available);
        assert!(!status_for("1.21.11", "forge").available);
        assert!(!status_for("1.8.9", "fabric").available);
    }

    #[test]
    fn installs_updates_and_removes_only_its_own_jar() {
        let game = tempfile::tempdir().unwrap();
        std::fs::create_dir_all(game.path().join("mods")).unwrap();
        std::fs::write(game.path().join("mods/other.jar"), b"x").unwrap();
        install(game.path(), Some(b"v1")).unwrap();
        assert_eq!(std::fs::read(game.path().join(TARGET)).unwrap(), b"v1");
        install(game.path(), Some(b"v2")).unwrap();
        assert_eq!(std::fs::read(game.path().join(TARGET)).unwrap(), b"v2");
        install(game.path(), None).unwrap();
        assert!(!game.path().join(TARGET).exists());
        assert!(game.path().join("mods/other.jar").exists());
    }

    fn fake_mod(path: &Path, id: &str) {
        let mut writer = zip::ZipWriter::new(std::fs::File::create(path).unwrap());
        writer.start_file("fabric.mod.json", zip::write::SimpleFileOptions::default()).unwrap();
        std::io::Write::write_all(&mut writer, format!(r#"{{"id":"{id}"}}"#).as_bytes()).unwrap();
        writer.finish().unwrap();
    }

    #[test]
    fn finds_fabric_api_by_mod_id() {
        let game = tempfile::tempdir().unwrap();
        let mods = game.path().join("mods");
        std::fs::create_dir_all(&mods).unwrap();
        assert!(!has_fabric_api(game.path()));
        fake_mod(&mods.join("api.jar"), "fabric-api");
        assert!(has_fabric_api(game.path()));
    }

    #[test]
    fn replaces_loose_zip_client_jars() {
        let game = tempfile::tempdir().unwrap();
        let mods = game.path().join("mods");
        std::fs::create_dir_all(&mods).unwrap();
        fake_mod(&mods.join("zipclient-1.0.0+1.21.11.jar"), "zipclient");
        fake_mod(&mods.join("other.jar"), "other");
        install(game.path(), Some(b"v1")).unwrap();
        assert!(!mods.join("zipclient-1.0.0+1.21.11.jar").exists());
        assert!(mods.join("other.jar").exists());
        assert_eq!(std::fs::read(game.path().join(TARGET)).unwrap(), b"v1");
    }

    #[test]
    fn leaves_unmanaged_file_alone() {
        let game = tempfile::tempdir().unwrap();
        std::fs::create_dir_all(game.path().join("mods")).unwrap();
        std::fs::write(game.path().join(TARGET), b"mine").unwrap();
        assert!(install(game.path(), Some(b"v1")).is_err());
        assert_eq!(std::fs::read(game.path().join(TARGET)).unwrap(), b"mine");
    }
}
