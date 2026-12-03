use crate::error::{Error, Result};
use crate::minecraft::{install, java, version};
use crate::net::{self, DownloadItem};
use crate::storage;
use crate::tasks::Reporter;
use serde::{Deserialize, Serialize};
use std::collections::{HashMap, VecDeque};
use crate::nbt::{self, Tag};
use std::path::{Path, PathBuf};
use std::process::Stdio;
use std::sync::{LazyLock, Mutex, OnceLock};
use std::time::{Duration, Instant};
use tauri::{AppHandle, Emitter};
use tokio::io::{AsyncBufReadExt, AsyncRead, AsyncReadExt, AsyncWriteExt, BufReader};
use tokio::sync::mpsc;

const LOG_LIMIT: usize = 2000;
const CONFIG_FILE: &str = "zip-server.json";

#[derive(Serialize, Deserialize, Clone, Default)]
#[serde(default, rename_all = "camelCase")]
pub struct SavedServer {
    pub id: String,
    pub name: String,
    pub address: String,
    pub instance_id: String,
    pub added: u64,
}

#[derive(Serialize, Deserialize, Default)]
#[serde(default)]
struct SavedFile {
    servers: Vec<SavedServer>,
}

static SAVED_LOCK: Mutex<()> = Mutex::new(());

fn saved_path() -> PathBuf {
    storage::root().join("servers.json")
}

fn load_saved() -> SavedFile {
    storage::read_json(&saved_path()).ok().flatten().unwrap_or_default()
}

pub fn saved() -> Vec<SavedServer> {
    load_saved().servers
}

fn valid_address(address: &str) -> bool {
    !address.is_empty() && address.len() <= 255 && address.chars().all(|c| c.is_ascii_alphanumeric() || ".-_:[]".contains(c))
}

pub fn save_server(mut server: SavedServer) -> Result<SavedServer> {
    let _guard = SAVED_LOCK.lock().map_err(|_| Error::msg("Server list busy"))?;
    server.address = server.address.trim().trim_start_matches("minecraft://").to_string();
    server.name = server.name.trim().chars().take(48).collect();
    if !valid_address(&server.address) {
        return Err(Error::msg("Enter a valid server address, like play.example.com or 127.0.0.1:25565"));
    }
    if server.name.is_empty() {
        server.name = server.address.clone();
    }
    let mut file = load_saved();
    let mut previous = None;
    match file.servers.iter_mut().find(|s| !server.id.is_empty() && s.id == server.id) {
        Some(existing) => {
            previous = Some(existing.address.clone());
            *existing = server.clone();
        }
        None => {
            server.id = format!("s{}", now_millis());
            server.added = crate::instances::now();
            file.servers.push(server.clone());
        }
    }
    storage::write_json(&saved_path(), &file)?;
    let (name, address) = (server.name.clone(), server.address.clone());
    std::thread::spawn(move || {
        for dir in game_dirs() {
            let _ = edit_dat(&dir, |list| upsert(list, previous.as_deref(), &name, &address));
        }
    });
    Ok(server)
}

pub fn remove_saved(id: &str) -> Result<()> {
    let _guard = SAVED_LOCK.lock().map_err(|_| Error::msg("Server list busy"))?;
    let mut file = load_saved();
    let removed: Vec<String> = file.servers.iter().filter(|s| s.id == id).map(|s| s.address.clone()).collect();
    file.servers.retain(|s| s.id != id);
    storage::write_json(&saved_path(), &file)?;
    std::thread::spawn(move || {
        for dir in game_dirs() {
            let _ = edit_dat(&dir, |list| {
                let before = list.len();
                list.retain(|entry| !removed.iter().any(|a| entry_ip(entry).map(|ip| ip.eq_ignore_ascii_case(a)).unwrap_or(false)));
                list.len() != before
            });
        }
    });
    Ok(())
}

fn game_dirs() -> Vec<PathBuf> {
    crate::instances::list().iter().filter(|i| i.loader != "horizon").filter_map(|i| crate::instances::game_dir(i).ok()).collect()
}

fn entry_ip(entry: &Tag) -> Option<&str> {
    entry.get("ip").and_then(Tag::as_str)
}

fn upsert(list: &mut Vec<Tag>, previous: Option<&str>, name: &str, address: &str) -> bool {
    let matches = |entry: &Tag, ip: &str| entry_ip(entry).map(|e| e.eq_ignore_ascii_case(ip)).unwrap_or(false);
    let index = previous.and_then(|old| list.iter().position(|e| matches(e, old))).or_else(|| list.iter().position(|e| matches(e, address)));
    match index {
        Some(i) => {
            let entry = &mut list[i];
            if entry_ip(entry) == Some(address) && entry.get("name").and_then(Tag::as_str) == Some(name) {
                return false;
            }
            entry.set("ip", Tag::String(address.into()));
            entry.set("name", Tag::String(name.into()));
        }
        None => list.push(Tag::Compound(vec![("ip".into(), Tag::String(address.into())), ("name".into(), Tag::String(name.into()))])),
    }
    true
}

fn edit_dat(game_dir: &Path, change: impl FnOnce(&mut Vec<Tag>) -> bool) -> Result<()> {
    let path = game_dir.join("servers.dat");
    let mut root = match std::fs::read(&path) {
        Ok(bytes) => nbt::read(&bytes)?,
        Err(_) => Tag::Compound(Vec::new()),
    };
    if !matches!(root.get("servers"), Some(Tag::List(..))) {
        root.set("servers", Tag::List(10, Vec::new()));
    }
    let Some(Tag::List(_, list)) = root.get_mut("servers") else { return Ok(()) };
    if !change(list) {
        return Ok(());
    }
    std::fs::create_dir_all(game_dir)?;
    storage::write_bytes_atomic(&path, &nbt::write(&root))
}

pub fn sync_into(game_dir: &Path) {
    let servers = saved();
    if servers.is_empty() {
        return;
    }
    let _ = edit_dat(game_dir, |list| {
        let mut changed = false;
        for server in &servers {
            if !list.iter().any(|e| entry_ip(e).map(|ip| ip.eq_ignore_ascii_case(&server.address)).unwrap_or(false)) {
                list.push(Tag::Compound(vec![("ip".into(), Tag::String(server.address.clone())), ("name".into(), Tag::String(server.name.clone()))]));
                changed = true;
            }
        }
        changed
    });
}

fn now_millis() -> u128 {
    std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map(|d| d.as_millis()).unwrap_or(0)
}

#[derive(Serialize, Default)]
#[serde(rename_all = "camelCase")]
pub struct ServerStatus {
    pub online: bool,
    pub motd: String,
    pub players_online: u32,
    pub players_max: u32,
    pub version: String,
    pub favicon: String,
    pub latency: u32,
    pub address: String,
    pub error: String,
}

fn write_varint(buf: &mut Vec<u8>, value: i32) {
    let mut v = value as u32;
    loop {
        if v & !0x7F == 0 {
            buf.push(v as u8);
            return;
        }
        buf.push((v & 0x7F | 0x80) as u8);
        v >>= 7;
    }
}

async fn read_varint<R: AsyncRead + Unpin>(reader: &mut R) -> Result<i32> {
    let mut out = 0u32;
    for i in 0..5 {
        let byte = reader.read_u8().await?;
        out |= ((byte & 0x7F) as u32) << (7 * i);
        if byte & 0x80 == 0 {
            return Ok(out as i32);
        }
    }
    Err(Error::msg("Malformed server response"))
}

pub fn parse_address(address: &str) -> (String, Option<u16>) {
    let address = address.trim();
    if let Some(rest) = address.strip_prefix('[') {
        if let Some((host, tail)) = rest.split_once(']') {
            return (host.to_string(), tail.strip_prefix(':').and_then(|p| p.parse().ok()));
        }
    }
    match address.rsplit_once(':') {
        Some((host, port)) if !host.contains(':') => (host.to_string(), port.parse().ok()),
        _ => (address.to_string(), None),
    }
}

static RESOLVER: OnceLock<Option<hickory_resolver::TokioResolver>> = OnceLock::new();

async fn resolve_srv(host: &str) -> Option<(String, u16)> {
    if host.parse::<std::net::IpAddr>().is_ok() || host.eq_ignore_ascii_case("localhost") || !host.contains('.') {
        return None;
    }
    let resolver = RESOLVER.get_or_init(|| hickory_resolver::TokioResolver::builder_tokio().ok().map(|b| b.build())).as_ref()?;
    let lookup = tokio::time::timeout(Duration::from_secs(3), resolver.srv_lookup(format!("_minecraft._tcp.{host}."))).await.ok()?.ok()?;
    let record = lookup.iter().min_by_key(|r| (r.priority(), std::cmp::Reverse(r.weight())))?;
    let target = record.target().to_utf8().trim_end_matches('.').to_string();
    (!target.is_empty()).then(|| (target, record.port()))
}

pub async fn resolve(address: &str) -> (String, u16) {
    let (host, port) = parse_address(address);
    match port {
        Some(port) => (host, port),
        None => resolve_srv(&host).await.unwrap_or((host, 25565)),
    }
}

fn flatten_text(value: &serde_json::Value) -> String {
    match value {
        serde_json::Value::String(s) => s.clone(),
        serde_json::Value::Array(items) => items.iter().map(flatten_text).collect(),
        serde_json::Value::Object(map) => {
            let mut out = map.get("text").map(flatten_text).unwrap_or_default();
            if let Some(extra) = map.get("extra") {
                out.push_str(&flatten_text(extra));
            }
            out
        }
        _ => String::new(),
    }
}

pub fn strip_codes(text: &str) -> String {
    let mut out = String::new();
    let mut chars = text.chars();
    while let Some(c) = chars.next() {
        if c == '§' {
            chars.next();
        } else {
            out.push(c);
        }
    }
    out
}

async fn query_legacy(host: &str, port: u16) -> Result<ServerStatus> {
    let started = Instant::now();
    let mut stream = tokio::net::TcpStream::connect((host, port)).await?;
    let latency = started.elapsed().as_millis() as u32;
    stream.write_all(&[0xFE, 0x01]).await?;
    if stream.read_u8().await? != 0xFF {
        return Err(Error::msg("Unexpected legacy response"));
    }
    let chars = stream.read_u16().await? as usize;
    let mut raw = vec![0u8; chars * 2];
    stream.read_exact(&mut raw).await?;
    let units: Vec<u16> = raw.chunks_exact(2).map(|c| u16::from_be_bytes([c[0], c[1]])).collect();
    let text = String::from_utf16_lossy(&units);
    Ok(parse_legacy(&text, latency))
}

pub fn parse_legacy(text: &str, latency: u32) -> ServerStatus {
    let (motd, version, online, max) = if let Some(rest) = text.strip_prefix("\u{a7}1\0") {
        let parts: Vec<&str> = rest.split('\0').collect();
        (parts.get(2).copied().unwrap_or(""), parts.get(1).copied().unwrap_or(""), parts.get(3).copied().unwrap_or("0"), parts.get(4).copied().unwrap_or("0"))
    } else {
        let mut parts = text.rsplitn(3, '\u{a7}');
        let max = parts.next().unwrap_or("0");
        let online = parts.next().unwrap_or("0");
        (parts.next().unwrap_or(""), "", online, max)
    };
    ServerStatus {
        online: true,
        motd: strip_codes(motd).trim().to_string(),
        players_online: online.trim().parse().unwrap_or(0),
        players_max: max.trim().parse().unwrap_or(0),
        version: strip_codes(version),
        latency,
        ..Default::default()
    }
}

fn connect_error(e: &std::io::Error) -> String {
    let text = e.to_string();
    let lower = text.to_lowercase();
    let reason = if lower.contains("no such host") || lower.contains("11001") || lower.contains("failed to lookup") || lower.contains("not known") {
        "address not found"
    } else if lower.contains("refused") || lower.contains("10061") {
        "server is offline or the port is wrong"
    } else if lower.contains("timed out") || lower.contains("10060") {
        "timed out"
    } else {
        text.as_str()
    };
    format!("Could not connect: {reason}")
}

async fn query(host: &str, port: u16) -> Result<(serde_json::Value, u32)> {
    let started = Instant::now();
    let mut stream = tokio::net::TcpStream::connect((host, port)).await.map_err(|e| Error::msg(connect_error(&e)))?;
    let latency = started.elapsed().as_millis() as u32;
    let mut handshake = Vec::new();
    write_varint(&mut handshake, 0);
    write_varint(&mut handshake, -1);
    write_varint(&mut handshake, host.len() as i32);
    handshake.extend_from_slice(host.as_bytes());
    handshake.extend_from_slice(&port.to_be_bytes());
    write_varint(&mut handshake, 1);
    let mut packet = Vec::new();
    write_varint(&mut packet, handshake.len() as i32);
    packet.extend_from_slice(&handshake);
    packet.extend_from_slice(&[1, 0]);
    stream.write_all(&packet).await?;
    let _length = read_varint(&mut stream).await?;
    if read_varint(&mut stream).await? != 0 {
        return Err(Error::msg("Unexpected server response"));
    }
    let size = read_varint(&mut stream).await?;
    if !(0..=1_048_576).contains(&size) {
        return Err(Error::msg("Server response too large"));
    }
    let mut body = vec![0u8; size as usize];
    stream.read_exact(&mut body).await?;
    Ok((serde_json::from_slice(&body)?, latency))
}

pub async fn ping(address: &str) -> ServerStatus {
    let (host, port) = resolve(address).await;
    let shown = if port == 25565 { host.clone() } else { format!("{host}:{port}") };
    let mut status = match tokio::time::timeout(Duration::from_secs(6), query(&host, port)).await {
        Ok(Ok((json, latency))) => ServerStatus {
            online: true,
            motd: strip_codes(&flatten_text(&json["description"])).trim().to_string(),
            players_online: json["players"]["online"].as_u64().unwrap_or(0) as u32,
            players_max: json["players"]["max"].as_u64().unwrap_or(0) as u32,
            version: strip_codes(json["version"]["name"].as_str().unwrap_or("")),
            favicon: json["favicon"].as_str().filter(|f| f.starts_with("data:image/png;base64,")).unwrap_or("").to_string(),
            latency,
            ..Default::default()
        },
        Ok(Err(e)) if !e.0.starts_with("Could not connect") => match tokio::time::timeout(Duration::from_secs(4), query_legacy(&host, port)).await {
            Ok(Ok(status)) => status,
            _ => ServerStatus { error: e.0, ..Default::default() },
        },
        Ok(Err(e)) => ServerStatus { error: e.0, ..Default::default() },
        Err(_) => ServerStatus { error: "Timed out".into(), ..Default::default() },
    };
    status.address = shown;
    status
}

#[derive(Serialize, Deserialize, Clone, Default)]
#[serde(default, rename_all = "camelCase")]
pub struct HostedServer {
    pub id: String,
    pub name: String,
    pub minecraft: String,
    pub memory: u32,
    pub port: u16,
    pub motd: String,
    pub created: u64,
    pub software: String,
    pub loader_version: String,
    pub launch: Vec<String>,
    #[serde(skip_deserializing)]
    pub state: String,
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct NewHostedServer {
    pub name: String,
    pub minecraft: String,
    pub memory: u32,
    pub port: u16,
    #[serde(default)]
    pub motd: String,
    #[serde(default)]
    pub software: String,
    pub accept_eula: bool,
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct HostedPatch {
    pub name: Option<String>,
    pub memory: Option<u32>,
    pub port: Option<u16>,
    pub motd: Option<String>,
}

const SOFTWARE: [&str; 10] = ["vanilla", "paper", "folia", "purpur", "spigot", "bukkit", "fabric", "forge", "neoforge", "quilt"];
const PAPER_API: &str = "https://fill.papermc.io/v3/projects";
const PURPUR_API: &str = "https://api.purpurmc.org/v2/purpur";
const SPIGOT_VERSIONS: &str = "https://hub.spigotmc.org/versions";
const BUILD_TOOLS: &str = "https://hub.spigotmc.org/jenkins/job/BuildTools/lastSuccessfulBuild/artifact/target/BuildTools.jar";
const FABRIC_META: &str = "https://meta.fabricmc.net/v2";
const QUILT_INSTALLER: &str = "https://maven.quiltmc.org/repository/release/org/quiltmc/quilt-installer";
const FORGE_MAVEN: &str = "https://maven.minecraftforge.net/net/minecraftforge/forge";
const NEOFORGE_MAVEN: &str = "https://maven.neoforged.net/releases/net/neoforged";

fn valid_software(software: &str) -> Result<String> {
    match software.trim() {
        "" => Ok("vanilla".into()),
        s if SOFTWARE.contains(&s) => Ok(s.into()),
        other => Err(Error::msg(format!("Unknown server software: {other}"))),
    }
}

fn software_name(software: &str) -> &'static str {
    match software {
        "paper" => "Paper",
        "folia" => "Folia",
        "purpur" => "Purpur",
        "spigot" => "Spigot",
        "bukkit" => "Bukkit",
        "fabric" => "Fabric",
        "forge" => "Forge",
        "neoforge" => "NeoForge",
        "quilt" => "Quilt",
        _ => "Vanilla",
    }
}

pub fn content_kind(software: &str) -> Option<(&'static str, &'static str)> {
    match software {
        "paper" | "folia" | "purpur" | "spigot" | "bukkit" => Some(("plugins", "plugin")),
        "fabric" | "forge" | "neoforge" | "quilt" => Some(("mods", "servermod")),
        _ => None,
    }
}

static ONLINE: LazyLock<Mutex<HashMap<String, std::collections::BTreeSet<String>>>> = LazyLock::new(|| Mutex::new(HashMap::new()));

struct Running {
    state: String,
    input: Option<mpsc::UnboundedSender<String>>,
    pid: Option<u32>,
}

static RUNNING: LazyLock<Mutex<HashMap<String, Running>>> = LazyLock::new(|| Mutex::new(HashMap::new()));
static LOGS: LazyLock<Mutex<HashMap<String, VecDeque<String>>>> = LazyLock::new(|| Mutex::new(HashMap::new()));

pub fn hosted_root() -> PathBuf {
    storage::root().join("hosted-servers")
}

fn hosted_dir(id: &str) -> Result<PathBuf> {
    if id.is_empty() || !id.chars().all(|c| c.is_ascii_alphanumeric() || c == '-') {
        return Err(Error::msg("Invalid server id"));
    }
    Ok(hosted_root().join(id))
}

fn state_of(id: &str) -> String {
    RUNNING.lock().ok().and_then(|r| r.get(id).map(|s| s.state.clone())).unwrap_or_else(|| "stopped".into())
}

fn load_hosted(id: &str) -> Result<HostedServer> {
    let mut server: HostedServer = storage::read_json(&hosted_dir(id)?.join(CONFIG_FILE))?.ok_or_else(|| Error::msg("Server not found"))?;
    if server.software.is_empty() {
        server.software = "vanilla".into();
    }
    server.state = state_of(&server.id);
    Ok(server)
}

pub fn hosted_list() -> Vec<HostedServer> {
    let mut out: Vec<HostedServer> = std::fs::read_dir(hosted_root())
        .map(|entries| entries.flatten().filter_map(|e| load_hosted(&e.file_name().to_string_lossy()).ok()).collect())
        .unwrap_or_default();
    out.sort_by_key(|s| s.created);
    out
}

fn properties(server: &HostedServer) -> String {
    let motd: String = server.motd.chars().filter(|c| !c.is_control()).take(59).collect();
    format!("server-port={}\nmotd={}\nonline-mode=true\nenable-status=true\nmax-players=10\nview-distance=10\nsimulation-distance=8\nspawn-protection=0\n", server.port, if motd.is_empty() { "A Zip server".into() } else { motd })
}

pub fn hosted_create(request: NewHostedServer) -> Result<HostedServer> {
    if !request.accept_eula {
        return Err(Error::msg("You must accept the Minecraft EULA to host a server"));
    }
    let name = crate::instances::validate_name(&request.name)?;
    if request.minecraft.trim().is_empty() {
        return Err(Error::msg("Choose a Minecraft version"));
    }
    if request.port < 1024 {
        return Err(Error::msg("Use a port between 1024 and 65535"));
    }
    if hosted_list().iter().any(|s| s.port == request.port) {
        return Err(Error::msg(format!("Another server already uses port {}", request.port)));
    }
    let server = HostedServer {
        id: format!("srv-{}", now_millis()),
        name,
        minecraft: request.minecraft.trim().to_string(),
        memory: request.memory.clamp(1024, 32768),
        port: request.port,
        motd: request.motd.trim().to_string(),
        created: crate::instances::now(),
        software: valid_software(&request.software)?,
        loader_version: String::new(),
        launch: Vec::new(),
        state: "stopped".into(),
    };
    let dir = hosted_dir(&server.id)?;
    std::fs::create_dir_all(&dir)?;
    std::fs::write(dir.join("eula.txt"), "eula=true\n")?;
    std::fs::write(dir.join("server.properties"), properties(&server))?;
    storage::write_json(&dir.join(CONFIG_FILE), &server)?;
    Ok(server)
}

pub fn hosted_update(id: &str, patch: HostedPatch) -> Result<HostedServer> {
    let mut server = load_hosted(id)?;
    if let Some(name) = patch.name {
        server.name = crate::instances::validate_name(&name)?;
    }
    if let Some(memory) = patch.memory {
        server.memory = memory.clamp(1024, 32768);
    }
    if let Some(port) = patch.port {
        if port < 1024 {
            return Err(Error::msg("Use a port between 1024 and 65535"));
        }
        if hosted_list().iter().any(|s| s.id != server.id && s.port == port) {
            return Err(Error::msg(format!("Another server already uses port {port}")));
        }
        server.port = port;
    }
    if let Some(motd) = patch.motd {
        server.motd = motd.chars().filter(|c| !c.is_control()).take(59).collect::<String>().trim().to_string();
    }
    let dir = hosted_dir(id)?;
    storage::write_json(&dir.join(CONFIG_FILE), &server)?;
    let mut props = read_properties(&dir);
    set_property(&mut props, "server-port", &server.port.to_string());
    set_property(&mut props, "motd", if server.motd.is_empty() { "A Zip server" } else { &server.motd });
    write_properties(&dir, &props)?;
    Ok(server)
}

fn read_properties(dir: &Path) -> Vec<(String, String)> {
    std::fs::read_to_string(dir.join("server.properties"))
        .unwrap_or_default()
        .lines()
        .filter(|l| !l.trim_start().starts_with('#') && !l.trim().is_empty())
        .filter_map(|l| l.split_once('=').map(|(k, v)| (k.trim().to_string(), v.to_string())))
        .collect()
}

fn set_property(props: &mut Vec<(String, String)>, key: &str, value: &str) {
    match props.iter_mut().find(|(k, _)| k == key) {
        Some(entry) => entry.1 = value.to_string(),
        None => props.push((key.to_string(), value.to_string())),
    }
}

fn write_properties(dir: &Path, props: &[(String, String)]) -> Result<()> {
    let body: String = props.iter().map(|(k, v)| format!("{k}={}\n", v.replace(['\n', '\r'], " "))).collect();
    storage::write_bytes_atomic(&dir.join("server.properties"), format!("#Minecraft server properties\n{body}").as_bytes())
}

pub fn properties_get(id: &str) -> Result<Vec<(String, String)>> {
    Ok(read_properties(&hosted_dir_path(id)?))
}

pub fn properties_set(id: &str, props: Vec<(String, String)>) -> Result<HostedServer> {
    let dir = hosted_dir_path(id)?;
    for (k, _) in &props {
        if k.is_empty() || !k.chars().all(|c| c.is_ascii_alphanumeric() || matches!(c, '-' | '_' | '.')) {
            return Err(Error::msg(format!("Invalid property name: {k}")));
        }
    }
    let port = props.iter().find(|(k, _)| k == "server-port").and_then(|(_, v)| v.trim().parse::<u16>().ok());
    let motd = props.iter().find(|(k, _)| k == "motd").map(|(_, v)| v.clone());
    write_properties(&dir, &props)?;
    hosted_update(id, HostedPatch { name: None, memory: None, port, motd })
}

fn level_name(dir: &Path) -> String {
    read_properties(dir).into_iter().find(|(k, _)| k == "level-name").map(|(_, v)| v.trim().to_string()).filter(|v| !v.is_empty()).unwrap_or_else(|| "world".into())
}

fn require_stopped(id: &str, what: &str) -> Result<()> {
    if state_of(id) != "stopped" {
        return Err(Error::msg(format!("Stop the server before {what}")));
    }
    Ok(())
}

fn plain(name: &str) -> Result<&str> {
    if name.is_empty() || name.contains(['/', '\\', ':']) || name.contains("..") {
        return Err(Error::msg("Invalid name"));
    }
    Ok(name)
}

fn dir_size(path: &Path) -> u64 {
    let mut total = 0;
    let mut stack = vec![path.to_path_buf()];
    while let Some(dir) = stack.pop() {
        for entry in std::fs::read_dir(&dir).into_iter().flatten().flatten() {
            match entry.metadata() {
                Ok(m) if m.is_dir() => stack.push(entry.path()),
                Ok(m) => total += m.len(),
                Err(_) => {}
            }
        }
    }
    total
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
pub struct ServerWorld {
    pub folder: String,
    pub size: u64,
    pub active: bool,
}

pub fn worlds(id: &str) -> Result<Vec<ServerWorld>> {
    let dir = hosted_dir_path(id)?;
    let active = level_name(&dir);
    let mut out: Vec<ServerWorld> = std::fs::read_dir(&dir)?
        .flatten()
        .filter(|e| e.path().join("level.dat").is_file())
        .map(|e| {
            let folder = e.file_name().to_string_lossy().into_owned();
            ServerWorld { size: dir_size(&e.path()), active: folder == active, folder }
        })
        .collect();
    if !out.iter().any(|w| w.active) {
        out.insert(0, ServerWorld { folder: active, size: 0, active: true });
    }
    out.sort_by(|a, b| b.active.cmp(&a.active).then(a.folder.to_lowercase().cmp(&b.folder.to_lowercase())));
    Ok(out)
}

pub fn set_world(id: &str, folder: &str) -> Result<()> {
    require_stopped(id, "switching worlds")?;
    let dir = hosted_dir_path(id)?;
    let mut props = read_properties(&dir);
    set_property(&mut props, "level-name", plain(folder)?);
    write_properties(&dir, &props)
}

pub fn delete_world(id: &str, folder: &str) -> Result<()> {
    require_stopped(id, "deleting a world")?;
    let dir = hosted_dir_path(id)?;
    if level_name(&dir) == folder {
        return Err(Error::msg("Switch to another world before deleting this one"));
    }
    let path = dir.join(plain(folder)?);
    if !path.join("level.dat").is_file() {
        return Err(Error::msg("That folder is not a world"));
    }
    std::fs::remove_dir_all(path)?;
    Ok(())
}

pub fn import_world(id: &str, instance_id: &str, world: &str) -> Result<String> {
    require_stopped(id, "adding a world")?;
    let dir = hosted_dir_path(id)?;
    let source = crate::instances::game_dir(&crate::instances::get(instance_id)?)?.join("saves").join(plain(world)?);
    if !source.join("level.dat").is_file() {
        return Err(Error::msg("That world was not found"));
    }
    let mut folder = world.to_string();
    let mut n = 2;
    while dir.join(&folder).exists() {
        folder = format!("{world} ({n})");
        n += 1;
    }
    let target = dir.join(&folder);
    let mut stack = vec![source.clone()];
    while let Some(current) = stack.pop() {
        for entry in std::fs::read_dir(&current)?.flatten() {
            let path = entry.path();
            let relative = path.strip_prefix(&source).map_err(|_| Error::msg("Path error"))?;
            if relative.to_string_lossy() == "session.lock" {
                continue;
            }
            let to = target.join(relative);
            if entry.file_type()?.is_dir() {
                std::fs::create_dir_all(&to)?;
                stack.push(path);
            } else {
                if let Some(parent) = to.parent() {
                    std::fs::create_dir_all(parent)?;
                }
                std::fs::copy(&path, &to)?;
            }
        }
    }
    set_world(id, &folder)?;
    Ok(folder)
}

pub async fn download_world(app: &AppHandle, id: &str, source: &str, project_id: &str, version_id: Option<String>) -> Result<String> {
    require_stopped(id, "adding a world")?;
    let server = load_hosted(id)?;
    let dir = hosted_dir_path(id)?;
    let reporter = Reporter::new(app, format!("server-content:{id}"));
    let result = crate::content::install_world(source, project_id, version_id, &server.minecraft, &dir, &reporter).await;
    reporter.phase("");
    let folder = result?;
    set_world(id, &folder)?;
    Ok(folder)
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
pub struct ServerPlugin {
    pub file: String,
    pub enabled: bool,
    pub size: u64,
    pub title: String,
    pub version: String,
    pub source: String,
    pub project_id: String,
    pub version_id: String,
    pub icon_url: String,
}

fn content_folder(id: &str) -> Result<&'static str> {
    let server = load_hosted(id)?;
    content_kind(&server.software).map(|(folder, _)| folder).ok_or_else(|| Error::msg("This server's loader isn't supported"))
}

pub fn plugins(id: &str) -> Result<Vec<ServerPlugin>> {
    let dir = hosted_dir_path(id)?;
    let Ok(folder) = content_folder(id) else { return Ok(Vec::new()) };
    let tracked: HashMap<String, crate::content::DatapackSource> = crate::content::tracked(&dir, &format!("{folder}/"))?.into_iter().map(|s| (s.file.clone(), s)).collect();
    let mut out: Vec<ServerPlugin> = std::fs::read_dir(dir.join(folder))
        .into_iter()
        .flatten()
        .flatten()
        .filter_map(|e| {
            let file = e.file_name().to_string_lossy().into_owned();
            let lower = file.to_ascii_lowercase();
            if !(lower.ends_with(".jar") || lower.ends_with(".jar.disabled")) || !e.path().is_file() {
                return None;
            }
            let base = file.trim_end_matches(".disabled").to_string();
            let info = tracked.get(&base);
            Some(ServerPlugin {
                enabled: !lower.ends_with(".disabled"),
                size: e.metadata().map(|m| m.len()).unwrap_or(0),
                title: info.map(|i| i.title.clone()).unwrap_or_else(|| base.trim_end_matches(".jar").to_string()),
                version: info.map(|i| i.version.clone()).unwrap_or_default(),
                source: info.map(|i| i.source.clone()).unwrap_or_else(|| "local".into()),
                project_id: info.map(|i| i.project_id.clone()).unwrap_or_default(),
                version_id: info.map(|i| i.version_id.clone()).unwrap_or_default(),
                icon_url: info.map(|i| i.icon_url.clone()).unwrap_or_default(),
                file,
            })
        })
        .collect();
    out.sort_by_key(|p| p.title.to_lowercase());
    Ok(out)
}

pub async fn add_plugin(app: &AppHandle, id: &str, source: &str, project_id: &str, version_id: Option<String>) -> Result<String> {
    let server = load_hosted(id)?;
    let dir = hosted_dir_path(id)?;
    let (folder, kind) = content_kind(&server.software).ok_or_else(|| Error::msg("This server's loader isn't supported"))?;
    let reporter = Reporter::new(app, format!("server-content:{id}"));
    let result = crate::content::install_server_content(&dir, folder, kind, &server.software, source, project_id, version_id, &server.minecraft, &reporter).await;
    reporter.phase("");
    result
}

pub fn remove_plugin(id: &str, file: &str) -> Result<()> {
    let path = hosted_dir_path(id)?.join(content_folder(id)?).join(plain(file)?);
    std::fs::remove_file(path)?;
    Ok(())
}

pub fn toggle_plugin(id: &str, file: &str, enabled: bool) -> Result<()> {
    let plugins = hosted_dir_path(id)?.join(content_folder(id)?);
    let current = plugins.join(plain(file)?);
    let base = file.trim_end_matches(".disabled");
    let target = if enabled { plugins.join(base) } else { plugins.join(format!("{base}.disabled")) };
    if current != target {
        std::fs::rename(current, target)?;
    }
    Ok(())
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
pub struct ServerFile {
    pub name: String,
    pub path: String,
    pub dir: bool,
    pub size: u64,
    pub modified: u64,
    pub text: bool,
}

const TEXT_EXT: [&str; 20] = ["properties", "txt", "json", "yml", "yaml", "toml", "cfg", "conf", "log", "md", "ini", "sk", "mcmeta", "csv", "xml", "js", "sh", "bat", "snbt", "json5"];

fn is_text(name: &str) -> bool {
    name.rsplit_once('.').is_some_and(|(_, ext)| TEXT_EXT.contains(&ext.to_ascii_lowercase().as_str()))
}

fn server_path(id: &str, relative: &str) -> Result<PathBuf> {
    let dir = hosted_dir_path(id)?;
    let relative = relative.trim_matches(['/', '\\']);
    if relative.is_empty() {
        return Ok(dir);
    }
    storage::safe_join(&dir, relative)
}

pub fn files(id: &str, relative: &str) -> Result<Vec<ServerFile>> {
    let dir = server_path(id, relative)?;
    let base = relative.trim_matches(['/', '\\']).replace('\\', "/");
    let mut out: Vec<ServerFile> = std::fs::read_dir(&dir)?
        .flatten()
        .filter_map(|e| {
            let meta = e.metadata().ok()?;
            let name = e.file_name().to_string_lossy().into_owned();
            if base.is_empty() && name == CONFIG_FILE {
                return None;
            }
            Some(ServerFile {
                path: if base.is_empty() { name.clone() } else { format!("{base}/{name}") },
                dir: meta.is_dir(),
                size: if meta.is_dir() { 0 } else { meta.len() },
                modified: meta.modified().ok().and_then(|t| t.duration_since(std::time::UNIX_EPOCH).ok()).map(|d| d.as_secs()).unwrap_or(0),
                text: !meta.is_dir() && is_text(&name),
                name,
            })
        })
        .collect();
    out.sort_by(|a, b| b.dir.cmp(&a.dir).then(a.name.to_lowercase().cmp(&b.name.to_lowercase())));
    Ok(out)
}

pub fn read_file(id: &str, relative: &str) -> Result<String> {
    let path = server_path(id, relative)?;
    if path.metadata()?.len() > 4 * 1024 * 1024 {
        return Err(Error::msg("This file is too large to open here. Use Open folder instead."));
    }
    String::from_utf8(std::fs::read(&path)?).map_err(|_| Error::msg("This file is not text, so it cannot be edited here"))
}

pub fn write_file(id: &str, relative: &str, content: &str) -> Result<()> {
    let path = server_path(id, relative)?;
    if path.file_name().is_some_and(|n| n == CONFIG_FILE) || !path.parent().is_some_and(|p| p.is_dir()) {
        return Err(Error::msg("This file cannot be saved here"));
    }
    storage::write_bytes_atomic(&path, content.as_bytes())
}

pub fn delete_file(id: &str, relative: &str) -> Result<()> {
    require_stopped(id, "deleting files")?;
    let path = server_path(id, relative)?;
    if path == hosted_dir_path(id)? || path.file_name().is_some_and(|n| n == CONFIG_FILE) {
        return Err(Error::msg("This cannot be deleted"));
    }
    if path.is_dir() {
        std::fs::remove_dir_all(path)?;
    } else {
        std::fs::remove_file(path)?;
    }
    Ok(())
}

#[derive(Serialize, Clone)]
#[serde(rename_all = "camelCase")]
pub struct ServerPlayer {
    pub name: String,
    pub uuid: String,
    pub online: bool,
    pub op: bool,
    pub banned: bool,
    pub whitelisted: bool,
    pub expires: String,
}

fn read_list(dir: &Path, file: &str) -> Vec<serde_json::Value> {
    std::fs::read_to_string(dir.join(file)).ok().and_then(|t| serde_json::from_str(&t).ok()).unwrap_or_default()
}

fn names_in(list: &[serde_json::Value]) -> std::collections::HashSet<String> {
    list.iter().filter_map(|v| v["name"].as_str().map(|n| n.to_lowercase())).collect()
}

pub fn players(id: &str) -> Result<Vec<ServerPlayer>> {
    let dir = hosted_dir_path(id)?;
    let cache = read_list(&dir, "usercache.json");
    let ops = names_in(&read_list(&dir, "ops.json"));
    let banned = names_in(&read_list(&dir, "banned-players.json"));
    let whitelist = names_in(&read_list(&dir, "whitelist.json"));
    let online: std::collections::BTreeSet<String> = ONLINE.lock().ok().and_then(|o| o.get(id).cloned()).unwrap_or_default();
    let mut out: Vec<ServerPlayer> = Vec::new();
    let mut push = |name: &str, uuid: &str, expires: &str| {
        let key = name.to_lowercase();
        if out.iter().any(|p| p.name.to_lowercase() == key) {
            return;
        }
        out.push(ServerPlayer {
            name: name.to_string(),
            uuid: uuid.to_string(),
            online: online.iter().any(|o| o.to_lowercase() == key),
            op: ops.contains(&key),
            banned: banned.contains(&key),
            whitelisted: whitelist.contains(&key),
            expires: expires.to_string(),
        });
    };
    for name in &online {
        let uuid = cache.iter().find(|c| c["name"].as_str().is_some_and(|n| n.eq_ignore_ascii_case(name))).and_then(|c| c["uuid"].as_str()).unwrap_or("");
        push(name, uuid, "");
    }
    for entry in &cache {
        if let Some(name) = entry["name"].as_str() {
            push(name, entry["uuid"].as_str().unwrap_or(""), entry["expiresOn"].as_str().unwrap_or(""));
        }
    }
    for file in ["ops.json", "banned-players.json", "whitelist.json"] {
        for entry in read_list(&dir, file) {
            if let Some(name) = entry["name"].as_str() {
                push(name, entry["uuid"].as_str().unwrap_or(""), "");
            }
        }
    }
    out.sort_by(|a, b| b.online.cmp(&a.online).then(a.name.to_lowercase().cmp(&b.name.to_lowercase())));
    Ok(out)
}

fn valid_player(name: &str) -> Result<&str> {
    if name.is_empty() || name.len() > 16 || !name.chars().all(|c| c.is_ascii_alphanumeric() || c == '_') {
        return Err(Error::msg("That is not a valid player name"));
    }
    Ok(name)
}

fn utc_stamp() -> String {
    let secs = std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map(|d| d.as_secs() as i64).unwrap_or(0);
    let (days, rem) = (secs.div_euclid(86400), secs.rem_euclid(86400));
    let z = days + 719468;
    let era = z.div_euclid(146097);
    let doe = z - era * 146097;
    let yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365;
    let doy = doe - (365 * yoe + yoe / 4 - yoe / 100);
    let mp = (5 * doy + 2) / 153;
    let day = doy - (153 * mp + 2) / 5 + 1;
    let month = if mp < 10 { mp + 3 } else { mp - 9 };
    let year = yoe + era * 400 + if month <= 2 { 1 } else { 0 };
    format!("{year:04}-{month:02}-{day:02} {:02}:{:02}:{:02} +0000", rem / 3600, rem % 3600 / 60, rem % 60)
}

fn edit_list(dir: &Path, file: &str, change: impl FnOnce(&mut Vec<serde_json::Value>)) -> Result<()> {
    let mut list = read_list(dir, file);
    change(&mut list);
    storage::write_bytes_atomic(&dir.join(file), &serde_json::to_vec_pretty(&list)?)
}

pub fn player_action(id: &str, action: &str, name: &str) -> Result<()> {
    let name = valid_player(name)?;
    if state_of(id) == "running" {
        let line = match action {
            "op" | "deop" | "kick" | "pardon" => format!("{action} {name}"),
            "ban" => format!("ban {name} Banned by an operator"),
            "whitelist" => format!("whitelist add {name}"),
            "unwhitelist" => format!("whitelist remove {name}"),
            _ => return Err(Error::msg("Unknown action")),
        };
        return command(id, &line);
    }
    if action == "kick" {
        return Err(Error::msg("Kick works while the server is running"));
    }
    let dir = hosted_dir_path(id)?;
    let uuid = read_list(&dir, "usercache.json")
        .iter()
        .find(|c| c["name"].as_str().is_some_and(|n| n.eq_ignore_ascii_case(name)))
        .and_then(|c| c["uuid"].as_str().map(String::from));
    let same = |v: &serde_json::Value| v["name"].as_str().is_some_and(|n| n.eq_ignore_ascii_case(name));
    match action {
        "deop" => edit_list(&dir, "ops.json", |l| l.retain(|v| !same(v))),
        "pardon" => edit_list(&dir, "banned-players.json", |l| l.retain(|v| !same(v))),
        "unwhitelist" => edit_list(&dir, "whitelist.json", |l| l.retain(|v| !same(v))),
        "op" | "ban" | "whitelist" => {
            let uuid = uuid.ok_or_else(|| Error::msg(format!("{name} has not joined this server yet. Start the server to do this.")))?;
            match action {
                "op" => edit_list(&dir, "ops.json", |l| {
                    l.retain(|v| !same(v));
                    l.push(serde_json::json!({ "uuid": uuid, "name": name, "level": 4, "bypassesPlayerLimit": false }));
                }),
                "ban" => edit_list(&dir, "banned-players.json", |l| {
                    l.retain(|v| !same(v));
                    l.push(serde_json::json!({ "uuid": uuid, "name": name, "created": utc_stamp(), "source": "Zip", "expires": "forever", "reason": "Banned by an operator" }));
                }),
                _ => edit_list(&dir, "whitelist.json", |l| {
                    l.retain(|v| !same(v));
                    l.push(serde_json::json!({ "uuid": uuid, "name": name }));
                }),
            }
        }
        _ => Err(Error::msg("Unknown action")),
    }
}

fn track_player(id: &str, line: &str) {
    let message = line.rsplit_once("]: ").map(|(_, m)| m).unwrap_or(line).trim();
    let (name, joined) = if let Some(n) = message.strip_suffix(" joined the game") {
        (n, true)
    } else if let Some(n) = message.strip_suffix(" left the game") {
        (n, false)
    } else {
        return;
    };
    if valid_player(name).is_err() {
        return;
    }
    if let Ok(mut online) = ONLINE.lock() {
        let set = online.entry(id.to_string()).or_default();
        if joined {
            set.insert(name.to_string());
        } else {
            set.remove(name);
        }
    }
}

#[derive(Serialize, Clone)]
#[serde(rename_all = "camelCase")]
pub struct SoftwareVersion {
    pub version: String,
    pub stable: bool,
}

fn no_build(software: &str, minecraft: &str) -> Error {
    Error::msg(format!("{} has no build for Minecraft {minecraft}", software_name(software)))
}

pub async fn software_versions(minecraft: &str, software: &str) -> Result<Vec<SoftwareVersion>> {
    let software = valid_software(software)?;
    let list = match software.as_str() {
        "vanilla" => vec![SoftwareVersion { version: minecraft.to_string(), stable: true }],
        "paper" | "folia" => {
            let builds: Vec<serde_json::Value> = net::get_json(&format!("{PAPER_API}/{software}/versions/{minecraft}/builds")).await.map_err(|_| no_build(&software, minecraft))?;
            builds
                .iter()
                .filter_map(|b| Some(SoftwareVersion { version: b["id"].as_u64()?.to_string(), stable: matches!(b["channel"].as_str(), Some("STABLE" | "RECOMMENDED")) }))
                .collect()
        }
        "purpur" => {
            let info: serde_json::Value = net::get_json(&format!("{PURPUR_API}/{minecraft}")).await.map_err(|_| no_build(&software, minecraft))?;
            info["builds"]["all"].as_array().map(|all| all.iter().rev().filter_map(|b| b.as_str()).map(|b| SoftwareVersion { version: b.to_string(), stable: true }).collect()).unwrap_or_default()
        }
        "spigot" | "bukkit" => {
            net::get_json::<serde_json::Value>(&format!("{SPIGOT_VERSIONS}/{minecraft}.json")).await.map_err(|_| no_build(&software, minecraft))?;
            vec![SoftwareVersion { version: minecraft.to_string(), stable: true }]
        }
        _ => {
            if software == "fabric" && crate::minecraft::loaders::legacy_fabric(minecraft) {
                return Err(Error::msg("Fabric servers need Minecraft 1.14 or newer"));
            }
            crate::minecraft::loaders::list(&software, minecraft).await?.into_iter().map(|v| SoftwareVersion { version: v.version, stable: v.stable }).collect()
        }
    };
    if list.is_empty() {
        return Err(no_build(&software, minecraft));
    }
    Ok(list)
}

pub async fn install_software(app: &AppHandle, id: &str, software: &str, version: &str, clean: bool) -> Result<HostedServer> {
    let server = load_hosted(id)?;
    {
        let mut running = RUNNING.lock().map_err(|_| Error::msg("Server registry busy"))?;
        if running.contains_key(id) {
            return Err(Error::msg("Stop the server first"));
        }
        running.insert(id.to_string(), Running { state: "preparing".into(), input: None, pid: None });
    }
    set_state(app, id, "preparing", None);
    let result = install_software_inner(app, server, software, version, clean).await;
    set_state(app, id, "stopped", None);
    result.map(|mut s| {
        s.state = "stopped".into();
        s
    })
}

async fn install_software_inner(app: &AppHandle, mut server: HostedServer, software: &str, version: &str, clean: bool) -> Result<HostedServer> {
    let software = valid_software(software)?;
    let dir = hosted_dir(&server.id)?;
    let mc = server.minecraft.clone();
    let reporter = Reporter::new(app, format!("server:{}", server.id));
    let version = if version.trim().is_empty() {
        reporter.phase("Finding a version");
        let list = software_versions(&mc, &software).await?;
        list.iter().find(|v| v.stable).or(list.first()).map(|v| v.version.clone()).unwrap_or_default()
    } else {
        version.trim().to_string()
    };
    if let Ok(mut logs) = LOGS.lock() {
        logs.insert(server.id.clone(), VecDeque::new());
    }
    push_logs(app, &server.id, vec![format!("Installing {} {version} for Minecraft {mc}", software_name(&software))]);
    if clean {
        reporter.phase("Cleaning server files");
        clean_dir(&dir, &server)?;
    }
    let _lock = crate::game::INSTALL_LOCK.lock().await;
    reporter.phase(&format!("Downloading Minecraft {mc} files"));
    install::ensure_vanilla_json(&mc).await?;
    let meta = version::load_local(&storage::versions_dir(), &mc)?;
    reporter.phase("Preparing Java");
    let java_path = java::select(meta.java_version.as_ref(), None, reporter.progress()).await?;
    let tools = storage::cache_dir().join("server-installers");
    std::fs::create_dir_all(&tools)?;
    let jar = |name: &str| vec!["-jar".to_string(), name.to_string()];
    let launch = match software.as_str() {
        "vanilla" => {
            vanilla_jar(&dir, &meta, &reporter).await?;
            jar("server.jar")
        }
        "paper" | "folia" => {
            let build: serde_json::Value = net::get_json(&format!("{PAPER_API}/{software}/versions/{mc}/builds/{version}")).await.map_err(|_| no_build(&software, &mc))?;
            let download = &build["downloads"]["server:default"];
            let url = download["url"].as_str().ok_or_else(|| no_build(&software, &mc))?;
            let name = format!("{software}.jar");
            reporter.phase(&format!("Downloading {} build {version}", software_name(&software)));
            fresh_download(url, &dir.join(&name), download["size"].as_u64(), &reporter).await?;
            jar(&name)
        }
        "purpur" => {
            reporter.phase(&format!("Downloading Purpur build {version}"));
            fresh_download(&format!("{PURPUR_API}/{mc}/{version}/download"), &dir.join("purpur.jar"), None, &reporter).await?;
            jar("purpur.jar")
        }
        "spigot" | "bukkit" => {
            let (_, major) = java::component_for(meta.java_version.as_ref());
            reporter.phase(&format!("Preparing Java {major} Development Kit"));
            let jdk = java::ensure_jdk(major, reporter.progress()).await?;
            let build_tools = tools.join("BuildTools.jar");
            let stale = std::fs::metadata(&build_tools).and_then(|m| m.modified()).ok().and_then(|t| t.elapsed().ok()).is_none_or(|age| age > Duration::from_secs(7 * 86400));
            if stale {
                reporter.phase("Downloading BuildTools");
                fresh_download(BUILD_TOOLS, &build_tools, None, &reporter).await?;
            }
            let target = if software == "spigot" { "spigot" } else { "craftbukkit" };
            reporter.phase(&format!("Building {} {mc}. This takes a few minutes", software_name(&software)));
            let work = tools.join("buildtools-work");
            std::fs::create_dir_all(&work)?;
            let args = vec!["-jar".into(), build_tools.to_string_lossy().into_owned(), "--rev".into(), mc.clone(), "--compile".into(), target.into(), "--output-dir".into(), dir.to_string_lossy().into_owned()];
            run_tool(app, &server.id, &jdk, &args, &work).await?;
            let built = format!("{target}-{mc}.jar");
            let name = format!("{software}.jar");
            if dir.join(&built).is_file() {
                std::fs::rename(dir.join(&built), dir.join(&name))?;
            } else if !dir.join(&name).is_file() {
                return Err(Error::msg(format!("BuildTools finished but {built} was not found")));
            }
            jar(&name)
        }
        "fabric" => {
            let installers: Vec<serde_json::Value> = net::get_json(&format!("{FABRIC_META}/versions/installer")).await?;
            let installer = installers.iter().find(|i| i["stable"].as_bool() == Some(true)).or(installers.first()).and_then(|i| i["version"].as_str()).ok_or_else(|| Error::msg("No Fabric installer found"))?;
            vanilla_jar(&dir, &meta, &reporter).await?;
            reporter.phase(&format!("Downloading Fabric {version}"));
            fresh_download(&format!("{FABRIC_META}/versions/loader/{mc}/{version}/{installer}/server/jar"), &dir.join("fabric-server-launch.jar"), None, &reporter).await?;
            jar("fabric-server-launch.jar")
        }
        "quilt" => {
            let metadata = String::from_utf8_lossy(&net::get_bytes(&format!("{QUILT_INSTALLER}/maven-metadata.xml")).await?).to_string();
            let latest = metadata.split("<release>").nth(1).and_then(|r| r.split("</release>").next()).map(str::trim).filter(|v| !v.is_empty()).ok_or_else(|| Error::msg("No Quilt installer found"))?.to_string();
            let installer = tools.join(format!("quilt-installer-{latest}.jar"));
            reporter.phase("Downloading the Quilt installer");
            net::download_all(vec![DownloadItem::new(format!("{QUILT_INSTALLER}/{latest}/quilt-installer-{latest}.jar"), installer.clone(), None, None)], reporter.progress(), false).await?;
            reporter.phase(&format!("Installing Quilt {version}"));
            let args = vec!["-jar".into(), installer.to_string_lossy().into_owned(), "install".into(), "server".into(), mc.clone(), version.clone(), "--download-server".into(), format!("--install-dir={}", dir.to_string_lossy())];
            run_tool(app, &server.id, &java_path, &args, &tools).await?;
            jar("quilt-server-launch.jar")
        }
        _ => {
            let url = match software.as_str() {
                "forge" => format!("{FORGE_MAVEN}/{version}/forge-{version}-installer.jar"),
                _ if version.starts_with("1.20.1-") => format!("{NEOFORGE_MAVEN}/forge/{version}/forge-{version}-installer.jar"),
                _ => format!("{NEOFORGE_MAVEN}/neoforge/{version}/neoforge-{version}-installer.jar"),
            };
            let installer = tools.join(format!("{software}-{version}-installer.jar"));
            reporter.phase(&format!("Downloading the {} installer", software_name(&software)));
            net::download_all(vec![DownloadItem::new(url, installer.clone(), None, None)], reporter.progress(), false).await?;
            reporter.phase(&format!("Installing {} {version}. This can take a minute", software_name(&software)));
            let args = vec!["-jar".into(), installer.to_string_lossy().into_owned(), "--installServer".into(), dir.to_string_lossy().into_owned()];
            run_tool(app, &server.id, &java_path, &args, &tools).await?;
            forge_launch(&dir).ok_or_else(|| Error::msg(format!("{} installed, but Zip could not find how to start it", software_name(&software))))?
        }
    };
    if !clean && server.software != software {
        let notes = switch_files(&dir, &server, &software, &launch)?;
        push_logs(app, &server.id, notes);
    }
    let _ = std::fs::write(dir.join("eula.txt"), "eula=true\n");
    server.software = software.clone();
    server.loader_version = if software == "vanilla" { String::new() } else { version.clone() };
    server.launch = if software == "vanilla" { Vec::new() } else { launch };
    storage::write_json(&dir.join(CONFIG_FILE), &server)?;
    push_logs(app, &server.id, vec![format!("{} {version} is installed", software_name(&software))]);
    reporter.phase("");
    Ok(server)
}

fn mod_family(software: &str) -> Option<&'static str> {
    match software {
        "fabric" | "quilt" => Some("fabric"),
        "forge" => Some("forge"),
        "neoforge" => Some("neoforge"),
        _ => None,
    }
}

fn has_files(dir: &Path) -> bool {
    std::fs::read_dir(dir).is_ok_and(|mut d| d.next().is_some())
}

fn switch_files(dir: &Path, old: &HostedServer, software: &str, launch: &[String]) -> Result<Vec<String>> {
    let mut notes = Vec::new();
    if let Some(jar) = old.launch.iter().skip_while(|a| *a != "-jar").nth(1) {
        if jar != "server.jar" && !launch.contains(jar) && !jar.contains(['/', '\\']) {
            let _ = std::fs::remove_file(dir.join(jar));
        }
    }
    let (from, to) = (mod_family(&old.software), mod_family(software));
    if from == to {
        return Ok(notes);
    }
    let mods = dir.join("mods");
    if let Some(from) = from.filter(|_| has_files(&mods)) {
        let aside = (1..).map(|n| if n == 1 { format!("mods-{from}") } else { format!("mods-{from}-{n}") }).find(|name| !dir.join(name).exists()).unwrap_or_default();
        std::fs::rename(&mods, dir.join(&aside))?;
        notes.push(format!("Moved the {} mods to the {aside} folder", software_name(&old.software)));
    }
    if let Some(to) = to {
        let saved = format!("mods-{to}");
        if !has_files(&mods) && dir.join(&saved).is_dir() {
            let _ = std::fs::remove_dir(&mods);
            std::fs::rename(dir.join(&saved), &mods)?;
            notes.push(format!("Brought back the mods from the {saved} folder"));
        }
    }
    Ok(notes)
}

async fn vanilla_jar(dir: &Path, meta: &version::VersionJson, reporter: &Reporter) -> Result<()> {
    let jar = meta.downloads.as_ref().and_then(|d| d.get("server")).ok_or_else(|| Error::msg(format!("Mojang publishes no server for Minecraft {}", meta.id)))?;
    net::download_all(vec![DownloadItem::new(jar.url.clone(), dir.join("server.jar"), jar.sha1.clone(), jar.size)], reporter.progress(), false).await
}

async fn fresh_download(url: &str, target: &Path, size: Option<u64>, reporter: &Reporter) -> Result<()> {
    let partial = target.with_extension("download");
    let _ = std::fs::remove_file(&partial);
    net::download_all(vec![DownloadItem::new(url.to_string(), partial.clone(), None, size)], reporter.progress(), false).await?;
    std::fs::rename(&partial, target)?;
    Ok(())
}

fn forge_launch(dir: &Path) -> Option<Vec<String>> {
    let script = std::fs::read_to_string(dir.join(if cfg!(windows) { "run.bat" } else { "run.sh" })).unwrap_or_default();
    for line in script.lines().rev().filter(|l| !l.contains("--onlyCheckJava")) {
        let tokens: Vec<&str> = line.split_whitespace().collect();
        if tokens.first().is_some_and(|t| t.trim_matches('"').ends_with("java")) && tokens.iter().any(|t| t.starts_with("@libraries/") || *t == "-jar") {
            let args: Vec<String> = tokens[1..].iter().filter(|t| !matches!(**t, "@user_jvm_args.txt" | "%*" | "\"$@\"" | "$@" | "nogui")).map(|t| t.to_string()).collect();
            if !args.is_empty() {
                return Some(args);
            }
        }
    }
    std::fs::read_dir(dir).ok()?.flatten().map(|e| e.file_name().to_string_lossy().into_owned()).find(|n| (n.starts_with("forge-") || n.starts_with("neoforge-")) && n.ends_with(".jar") && !n.contains("installer")).map(|n| vec!["-jar".into(), n])
}

fn clean_dir(dir: &Path, server: &HostedServer) -> Result<()> {
    for entry in std::fs::read_dir(dir)?.flatten() {
        if entry.file_name() == CONFIG_FILE {
            continue;
        }
        let path = entry.path();
        if path.is_dir() {
            std::fs::remove_dir_all(&path)?;
        } else {
            std::fs::remove_file(&path)?;
        }
    }
    std::fs::write(dir.join("eula.txt"), "eula=true\n")?;
    std::fs::write(dir.join("server.properties"), properties(server))?;
    Ok(())
}

async fn run_tool(app: &AppHandle, id: &str, java: &Path, args: &[String], cwd: &Path) -> Result<()> {
    let mut command = tokio::process::Command::new(java);
    command.args(args).current_dir(cwd).stdin(Stdio::null()).stdout(Stdio::piped()).stderr(Stdio::piped());
    crate::platform::hide_console(&mut command);
    let mut child = command.spawn().map_err(|e| Error::msg(format!("Could not start the installer: {e}")))?;
    let (line_tx, mut line_rx) = mpsc::unbounded_channel::<String>();
    for stream in [child.stdout.take().map(|s| Box::new(s) as Box<dyn AsyncRead + Unpin + Send>), child.stderr.take().map(|s| Box::new(s) as Box<dyn AsyncRead + Unpin + Send>)].into_iter().flatten() {
        let tx = line_tx.clone();
        tauri::async_runtime::spawn(async move {
            let mut lines = BufReader::new(stream).lines();
            while let Ok(Some(line)) = lines.next_line().await {
                if tx.send(line).is_err() {
                    break;
                }
            }
        });
    }
    drop(line_tx);
    let mut batch = Vec::new();
    let mut ticker = tokio::time::interval(Duration::from_millis(250));
    loop {
        tokio::select! {
            line = line_rx.recv() => match line {
                Some(line) => batch.push(line),
                None => break,
            },
            _ = ticker.tick() => push_logs(app, id, std::mem::take(&mut batch)),
        }
    }
    push_logs(app, id, batch);
    let status = child.wait().await?;
    if !status.success() {
        return Err(Error::msg(format!("The installer stopped with exit code {}. The console shows what went wrong.", status.code().unwrap_or(-1))));
    }
    Ok(())
}

pub fn hosted_delete(id: &str) -> Result<()> {
    if state_of(id) != "stopped" {
        return Err(Error::msg("Stop the server before deleting it"));
    }
    let dir = hosted_dir(id)?;
    if dir.join(CONFIG_FILE).is_file() {
        std::fs::remove_dir_all(dir)?;
    }
    Ok(())
}

pub fn hosted_dir_path(id: &str) -> Result<PathBuf> {
    let dir = hosted_dir(id)?;
    if !dir.join(CONFIG_FILE).is_file() {
        return Err(Error::msg("Server not found"));
    }
    Ok(dir)
}

pub fn logs(id: &str) -> Vec<String> {
    LOGS.lock().ok().and_then(|l| l.get(id).map(|q| q.iter().cloned().collect())).unwrap_or_default()
}

#[derive(Serialize, Clone)]
#[serde(rename_all = "camelCase")]
struct StateEvent {
    id: String,
    state: String,
    message: Option<String>,
}

#[derive(Serialize, Clone)]
#[serde(rename_all = "camelCase")]
struct LogEvent {
    id: String,
    lines: Vec<String>,
}

fn set_state(app: &AppHandle, id: &str, state: &str, message: Option<String>) {
    if let Ok(mut running) = RUNNING.lock() {
        if state == "stopped" {
            running.remove(id);
        } else if let Some(entry) = running.get_mut(id) {
            entry.state = state.into();
        }
    }
    let _ = app.emit("server-state", StateEvent { id: id.into(), state: state.into(), message });
}

fn push_logs(app: &AppHandle, id: &str, lines: Vec<String>) {
    if lines.is_empty() {
        return;
    }
    if let Ok(mut logs) = LOGS.lock() {
        let queue = logs.entry(id.to_string()).or_default();
        queue.extend(lines.iter().cloned());
        while queue.len() > LOG_LIMIT {
            queue.pop_front();
        }
    }
    let _ = app.emit("server-log", LogEvent { id: id.into(), lines });
}

pub async fn start(app: AppHandle, id: String) -> Result<()> {
    let server = load_hosted(&id)?;
    {
        let mut running = RUNNING.lock().map_err(|_| Error::msg("Server registry busy"))?;
        if running.contains_key(&id) {
            return Err(Error::msg("This server is already running"));
        }
        running.insert(id.clone(), Running { state: "preparing".into(), input: None, pid: None });
    }
    set_state(&app, &id, "preparing", None);
    match spawn(&app, &server).await {
        Ok(()) => Ok(()),
        Err(e) => {
            set_state(&app, &id, "stopped", Some(e.0.clone()));
            Err(e)
        }
    }
}

async fn spawn(app: &AppHandle, server: &HostedServer) -> Result<()> {
    let mut server = server.clone();
    if server.software != "vanilla" && server.launch.is_empty() {
        let software = server.software.clone();
        server = install_software_inner(app, server, &software, "", false).await?;
    }
    let server = &server;
    let dir = hosted_dir(&server.id)?;
    let reporter = Reporter::new(app, format!("server:{}", server.id));
    let java_path = {
        let _lock = crate::game::INSTALL_LOCK.lock().await;
        reporter.phase(&format!("Downloading Minecraft {} server", server.minecraft));
        install::ensure_vanilla_json(&server.minecraft).await?;
        let meta = version::load_local(&storage::versions_dir(), &server.minecraft)?;
        if server.software == "vanilla" {
            vanilla_jar(&dir, &meta, &reporter).await?;
        }
        reporter.phase("Preparing Java");
        java::select(meta.java_version.as_ref(), None, reporter.progress()).await?
    };
    let launch = if server.software == "vanilla" || server.launch.is_empty() { vec!["-jar".to_string(), "server.jar".to_string()] } else { server.launch.clone() };
    if let Ok(mut online) = ONLINE.lock() {
        online.remove(&server.id);
    }
    reporter.phase("");
    drop(reporter);
    let _ = std::fs::write(dir.join("eula.txt"), "eula=true\n");
    let props = dir.join("server.properties");
    if let Ok(text) = std::fs::read_to_string(&props) {
        let updated: Vec<String> = text.lines().map(|l| if l.starts_with("server-port=") { format!("server-port={}", server.port) } else { l.to_string() }).collect();
        let _ = std::fs::write(&props, updated.join("\n") + "\n");
    } else {
        std::fs::write(&props, properties(server))?;
    }
    let mut command = tokio::process::Command::new(&java_path);
    command
        .args([format!("-Xms{}M", (server.memory / 2).max(512)), format!("-Xmx{}M", server.memory)])
        .args(&launch)
        .arg("nogui")
        .current_dir(&dir)
        .stdin(Stdio::piped())
        .stdout(Stdio::piped())
        .stderr(Stdio::piped());
    crate::platform::hide_console(&mut command);
    let mut child = command.spawn().map_err(|e| Error::msg(format!("Could not start the server: {e}")))?;
    let (input_tx, mut input_rx) = mpsc::unbounded_channel::<String>();
    if let Some(mut stdin) = child.stdin.take() {
        tauri::async_runtime::spawn(async move {
            while let Some(line) = input_rx.recv().await {
                if stdin.write_all(format!("{line}\n").as_bytes()).await.is_err() || stdin.flush().await.is_err() {
                    break;
                }
            }
        });
    }
    if let Ok(mut running) = RUNNING.lock() {
        if let Some(entry) = running.get_mut(&server.id) {
            entry.input = Some(input_tx);
            entry.pid = child.id();
        }
    }
    if let Ok(mut logs) = LOGS.lock() {
        logs.insert(server.id.clone(), VecDeque::new());
    }
    set_state(app, &server.id, "starting", None);
    let (line_tx, mut line_rx) = mpsc::unbounded_channel::<String>();
    for stream in [child.stdout.take().map(|s| Box::new(s) as Box<dyn AsyncRead + Unpin + Send>), child.stderr.take().map(|s| Box::new(s) as Box<dyn AsyncRead + Unpin + Send>)].into_iter().flatten() {
        let tx = line_tx.clone();
        tauri::async_runtime::spawn(async move {
            let mut lines = BufReader::new(stream).lines();
            while let Ok(Some(line)) = lines.next_line().await {
                if tx.send(line).is_err() {
                    break;
                }
            }
        });
    }
    drop(line_tx);
    let app = app.clone();
    let id = server.id.clone();
    tauri::async_runtime::spawn(async move {
        let mut batch = Vec::new();
        let mut ticker = tokio::time::interval(Duration::from_millis(250));
        let mut ready = false;
        loop {
            tokio::select! {
                line = line_rx.recv() => match line {
                    Some(line) => {
                        if !ready && line.contains("Done (") && line.contains("For help") {
                            ready = true;
                            set_state(&app, &id, "running", None);
                        }
                        track_player(&id, &line);
                        batch.push(line);
                    }
                    None => break,
                },
                _ = ticker.tick() => push_logs(&app, &id, std::mem::take(&mut batch)),
            }
        }
        push_logs(&app, &id, batch);
        if let Ok(mut online) = ONLINE.lock() {
            online.remove(&id);
        }
        let status = child.wait().await.ok().and_then(|s| s.code());
        let message = status.filter(|c| *c != 0).map(|c| format!("The server stopped with exit code {c}"));
        set_state(&app, &id, "stopped", message);
    });
    Ok(())
}

pub fn command(id: &str, line: &str) -> Result<()> {
    let line = line.trim();
    if line.is_empty() {
        return Ok(());
    }
    let running = RUNNING.lock().map_err(|_| Error::msg("Server registry busy"))?;
    let input = running.get(id).and_then(|r| r.input.clone()).ok_or_else(|| Error::msg("This server is not running"))?;
    input.send(line.trim_start_matches('/').to_string()).map_err(|_| Error::msg("The server console is closed"))
}

pub fn stop(app: &AppHandle, id: &str) -> Result<()> {
    command(id, "stop")?;
    set_state(app, id, "stopping", None);
    let pid = RUNNING.lock().ok().and_then(|r| r.get(id).and_then(|e| e.pid));
    let id = id.to_string();
    tauri::async_runtime::spawn(async move {
        tokio::time::sleep(Duration::from_secs(45)).await;
        let still = RUNNING.lock().map(|r| r.get(&id).and_then(|e| e.pid) == pid && pid.is_some()).unwrap_or(false);
        if still {
            if let Some(pid) = pid {
                force_kill(pid);
            }
        }
    });
    Ok(())
}

fn force_kill(pid: u32) {
    let mut command = if cfg!(windows) {
        let mut c = std::process::Command::new("taskkill");
        c.args(["/PID", &pid.to_string(), "/T", "/F"]);
        c
    } else {
        let mut c = std::process::Command::new("kill");
        c.args(["-9", &pid.to_string()]);
        c
    };
    #[cfg(windows)]
    {
        use std::os::windows::process::CommandExt;
        command.creation_flags(0x0800_0000);
    }
    let _ = command.status();
}

pub fn running_count() -> usize {
    RUNNING.lock().map(|r| r.len()).unwrap_or(0)
}

pub fn shutdown() {
    let targets: Vec<(Option<mpsc::UnboundedSender<String>>, Option<u32>)> = RUNNING.lock().map(|r| r.values().map(|e| (e.input.clone(), e.pid)).collect()).unwrap_or_default();
    if targets.is_empty() {
        return;
    }
    for (input, _) in &targets {
        if let Some(input) = input {
            let _ = input.send("stop".into());
        }
    }
    let deadline = Instant::now() + Duration::from_secs(20);
    while running_count() > 0 && Instant::now() < deadline {
        std::thread::sleep(Duration::from_millis(200));
    }
    for (_, pid) in targets {
        if let Some(pid) = pid {
            if RUNNING.lock().map(|r| r.values().any(|e| e.pid == Some(pid))).unwrap_or(false) {
                force_kill(pid);
            }
        }
    }
}

pub fn lan_address() -> Option<String> {
    let socket = std::net::UdpSocket::bind("0.0.0.0:0").ok()?;
    socket.connect("192.0.2.1:9").ok()?;
    Some(socket.local_addr().ok()?.ip().to_string())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn varints() {
        let mut buf = Vec::new();
        write_varint(&mut buf, 300);
        assert_eq!(buf, vec![0xAC, 0x02]);
        buf.clear();
        write_varint(&mut buf, -1);
        assert_eq!(buf, vec![0xFF, 0xFF, 0xFF, 0xFF, 0x0F]);
    }

    #[tokio::test]
    async fn reads_varint() {
        let data: &[u8] = &[0xAC, 0x02];
        let mut reader = data;
        assert_eq!(read_varint(&mut reader).await.unwrap(), 300);
    }

    #[test]
    fn addresses() {
        assert_eq!(parse_address("play.example.com"), ("play.example.com".into(), None));
        assert_eq!(parse_address("1.2.3.4:25570"), ("1.2.3.4".into(), Some(25570)));
        assert_eq!(parse_address("[::1]:25566"), ("::1".into(), Some(25566)));
        assert!(valid_address("mc.host-1.net:25565"));
        assert!(!valid_address("bad host"));
    }

    #[test]
    fn legacy_status() {
        let s = parse_legacy("\u{a7}1\0127\01.6.4\0A \u{a7}aMinecraft Server\05\020", 9);
        assert_eq!((s.motd.as_str(), s.version.as_str(), s.players_online, s.players_max), ("A Minecraft Server", "1.6.4", 5, 20));
        let s = parse_legacy("Old server\u{a7}3\u{a7}10", 1);
        assert_eq!((s.motd.as_str(), s.players_online, s.players_max), ("Old server", 3, 10));
        assert_eq!(parse_address("mc.example.com"), ("mc.example.com".into(), None));
        assert_eq!(parse_address("mc.example.com:25570"), ("mc.example.com".into(), Some(25570)));
    }

    #[test]
    fn servers_dat_upsert() {
        let dir = tempfile::tempdir().unwrap();
        edit_dat(dir.path(), |list| upsert(list, None, "One", "one.example.com")).unwrap();
        edit_dat(dir.path(), |list| upsert(list, None, "Two", "two.example.com")).unwrap();
        edit_dat(dir.path(), |list| upsert(list, Some("one.example.com"), "Uno", "uno.example.com")).unwrap();
        edit_dat(dir.path(), |list| upsert(list, None, "Two", "two.example.com")).unwrap();
        let root = nbt::read(&std::fs::read(dir.path().join("servers.dat")).unwrap()).unwrap();
        let Some(Tag::List(_, list)) = root.get("servers") else { panic!() };
        let ips: Vec<&str> = list.iter().filter_map(entry_ip).collect();
        assert_eq!(ips, vec!["uno.example.com", "two.example.com"]);
    }

    #[test]
    fn tracks_players_and_properties() {
        track_player("t1", "[20:01:02] [Server thread/INFO]: Steve joined the game");
        track_player("t1", "[20:01:03 INFO]: Alex_2 joined the game");
        track_player("t1", "[20:01:04] [Server thread/INFO]: <Steve> I joined the game for real");
        assert_eq!(ONLINE.lock().unwrap().get("t1").unwrap().iter().cloned().collect::<Vec<_>>(), vec!["Alex_2", "Steve"]);
        track_player("t1", "[20:02:00] [Server thread/INFO]: Steve left the game");
        assert_eq!(ONLINE.lock().unwrap().get("t1").unwrap().len(), 1);
        let stamp = utc_stamp();
        assert_eq!(stamp.len(), 25);
        assert!(stamp.ends_with(" +0000") && stamp.starts_with("20"));
        assert!(valid_player("Notch").is_ok() && valid_player("bad name").is_err() && valid_player(&"x".repeat(17)).is_err());
        let dir = tempfile::tempdir().unwrap();
        std::fs::write(dir.path().join("server.properties"), "#Minecraft server properties\nserver-port=25565\nmotd=Hi\nlevel-name=world\n").unwrap();
        let mut props = read_properties(dir.path());
        set_property(&mut props, "level-name", "One Chunk");
        set_property(&mut props, "pvp", "false");
        write_properties(dir.path(), &props).unwrap();
        assert_eq!(level_name(dir.path()), "One Chunk");
        assert_eq!(read_properties(dir.path()).len(), 4);
        assert!(is_text("bukkit.yml") && is_text("ops.json") && !is_text("paper.jar"));
    }

    #[test]
    fn motd_text() {
        let v = serde_json::json!({"text": "§aHello ", "extra": [{"text": "World"}, "!"]});
        assert_eq!(strip_codes(&flatten_text(&v)), "Hello World!");
    }

    #[test]
    fn switching_loaders_keeps_mods_apart() {
        let dir = tempfile::tempdir().unwrap();
        let path = dir.path();
        std::fs::create_dir_all(path.join("mods")).unwrap();
        std::fs::write(path.join("mods/lithium.jar"), b"x").unwrap();
        std::fs::write(path.join("fabric-server-launch.jar"), b"x").unwrap();
        let fabric = HostedServer { software: "fabric".into(), launch: vec!["-jar".into(), "fabric-server-launch.jar".into()], ..Default::default() };
        let forge_args = vec!["@libraries/forge/win_args.txt".to_string()];
        assert_eq!(switch_files(path, &fabric, "forge", &forge_args).unwrap().len(), 1);
        assert!(path.join("mods-fabric/lithium.jar").is_file());
        assert!(!path.join("fabric-server-launch.jar").exists());
        std::fs::create_dir_all(path.join("mods")).unwrap();
        std::fs::write(path.join("mods/forge-mod.jar"), b"x").unwrap();
        let forge = HostedServer { software: "forge".into(), launch: forge_args, ..Default::default() };
        assert_eq!(switch_files(path, &forge, "quilt", &[]).unwrap().len(), 2);
        assert!(path.join("mods/lithium.jar").is_file());
        assert!(path.join("mods-forge/forge-mod.jar").is_file());
        let quilt = HostedServer { software: "quilt".into(), ..Default::default() };
        assert!(switch_files(path, &quilt, "fabric", &[]).unwrap().is_empty());
        assert!(path.join("mods/lithium.jar").is_file());
    }

    #[test]
    fn forge_launch_skips_java_check() {
        let dir = tempfile::tempdir().unwrap();
        let script = "java -jar forge-1-shim.jar --onlyCheckJava\njava @user_jvm_args.txt @libraries/net/minecraftforge/forge/1/win_args.txt %*\n";
        std::fs::write(dir.path().join(if cfg!(windows) { "run.bat" } else { "run.sh" }), script).unwrap();
        assert_eq!(forge_launch(dir.path()).unwrap(), vec!["@libraries/net/minecraftforge/forge/1/win_args.txt"]);
    }
}
