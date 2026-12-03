use crate::error::Result;
use crate::minecraft::{install, java, version};
use crate::storage;
use serde::Serialize;

#[derive(Serialize, Debug, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct Preset {
    pub memory_min: u32,
    pub memory_max: u32,
    pub jvm_args: String,
    pub java_major: u32,
    pub system_mb: u32,
    pub tier: String,
    pub gc: String,
}

const TIERS: [&str; 5] = ["Potato", "Low", "Mid", "High", "Extreme"];

pub fn system_memory_mb() -> u32 {
    crate::platform::total_memory_mb()
}

pub fn cpu_threads() -> u32 {
    std::thread::available_parallelism().map(|n| n.get() as u32).unwrap_or(4)
}

pub fn tier(system_mb: u32, threads: u32) -> usize {
    let ram = match system_mb {
        0..=6143 => 0,
        6144..=10239 => 1,
        10240..=14999 => 2,
        15000..=29999 => 3,
        _ => 4,
    };
    let cpu = match threads {
        0..=2 => 0,
        3..=4 => 1,
        5..=6 => 2,
        7..=11 => 3,
        _ => 4,
    };
    ram.min(cpu)
}

pub fn recommend(java_major: u32, loader: &str, system_mb: u32, threads: u32) -> Preset {
    let level = tier(system_mb, threads);
    let heavy = matches!(loader, "forge" | "neoforge");
    let base: u32 = match loader {
        "forge" | "neoforge" => 6144,
        "fabric" | "quilt" => 4096,
        _ if java_major <= 8 => 2048,
        _ => 3072,
    };
    let wanted = match level {
        0 => base.min(if heavy { 3072 } else { 2048 }),
        1 => base.min(if heavy { 4096 } else { 3072 }),
        4 => base + 2048,
        _ => base,
    };
    let cap = system_mb.saturating_sub(4096).min(system_mb * 6 / 10).max(1024);
    let memory_max = (wanted.min(cap) / 512 * 512).max(1024);
    let zgc = level == 4 && java_major >= 21;
    let memory_min = if zgc { memory_max } else { (memory_max / 2 / 512 * 512).max(512) };
    let mut args: Vec<String> = if zgc {
        let mut a = vec!["-XX:+UseZGC".to_string()];
        if java_major < 23 {
            a.push("-XX:+ZGenerational".into());
        }
        a.extend(["-XX:+AlwaysPreTouch".into(), "-XX:+DisableExplicitGC".into(), "-XX:+PerfDisableSharedMem".into()]);
        a
    } else {
        let region = if memory_max >= 12288 { "16M" } else { "8M" };
        let pause = if level == 0 { 100 } else { 200 };
        vec![
            "-XX:+UseG1GC".to_string(),
            "-XX:+ParallelRefProcEnabled".into(),
            format!("-XX:MaxGCPauseMillis={pause}"),
            "-XX:+UnlockExperimentalVMOptions".into(),
            "-XX:+DisableExplicitGC".into(),
            "-XX:G1NewSizePercent=30".into(),
            "-XX:G1MaxNewSizePercent=40".into(),
            format!("-XX:G1HeapRegionSize={region}"),
            "-XX:G1ReservePercent=20".into(),
            "-XX:G1HeapWastePercent=5".into(),
            "-XX:G1MixedGCCountTarget=4".into(),
            "-XX:InitiatingHeapOccupancyPercent=15".into(),
            "-XX:G1MixedGCLiveThresholdPercent=90".into(),
            "-XX:SurvivorRatio=32".into(),
            "-XX:+PerfDisableSharedMem".into(),
            "-XX:MaxTenuringThreshold=1".into(),
        ]
    };
    if !zgc && java_major <= 17 {
        args.push("-XX:G1RSetUpdatingPauseTimePercent=5".into());
    }
    if !zgc && java_major >= 25 {
        args.push("-XX:+UseCompactObjectHeaders".into());
    }
    if level <= 1 && java_major > 8 {
        args.push("-XX:+UseStringDeduplication".into());
    }
    if level == 0 && threads <= 4 {
        let gc_threads = threads.clamp(1, 2);
        args.push(format!("-XX:ParallelGCThreads={gc_threads}"));
        args.push("-XX:ConcGCThreads=1".into());
    }
    Preset {
        memory_min,
        memory_max,
        jvm_args: args.join(" "),
        java_major,
        system_mb,
        tier: TIERS[level].into(),
        gc: if zgc { "Generational ZGC" } else { "G1" }.into(),
    }
}

pub async fn preset_for(minecraft: &str, loader: &str) -> Result<Preset> {
    install::ensure_vanilla_json(minecraft).await?;
    let local = version::load_local(&storage::versions_dir(), minecraft)?;
    let (_, major) = java::component_for(local.java_version.as_ref());
    Ok(recommend(major, loader, system_memory_mb(), cpu_threads()))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn recommendations_scale_with_loader_and_system() {
        let big = recommend(21, "neoforge", 24576, 12);
        assert_eq!(big.tier, "High");
        assert_eq!(big.memory_max, 6144);
        assert_eq!(big.memory_min, 3072);
        assert!(!big.jvm_args.contains("G1RSetUpdatingPauseTimePercent"));
        let small = recommend(21, "forge", 8192, 8);
        assert_eq!(small.tier, "Low");
        assert_eq!(small.memory_max, 4096);
        let tiny = recommend(8, "vanilla", 4096, 2);
        assert_eq!(tiny.tier, "Potato");
        assert_eq!(tiny.memory_max, 1024);
        assert!(tiny.jvm_args.contains("G1RSetUpdatingPauseTimePercent"));
        assert!(tiny.jvm_args.contains("-XX:ParallelGCThreads=2"));
        assert_eq!(recommend(21, "vanilla", 16384, 8).memory_max, 3072);
        assert_eq!(recommend(17, "fabric", 16384, 8).memory_max, 4096);
        let top = recommend(21, "fabric", 65536, 16);
        assert_eq!(top.tier, "Extreme");
        assert_eq!(top.gc, "Generational ZGC");
        assert_eq!(top.memory_max, 6144);
        assert_eq!(top.memory_min, 6144);
        assert!(top.jvm_args.contains("-XX:+ZGenerational"));
        assert!(!recommend(25, "fabric", 65536, 16).jvm_args.contains("ZGenerational"));
        assert!(recommend(25, "fabric", 16384, 8).jvm_args.contains("UseCompactObjectHeaders"));
        assert_eq!(recommend(17, "fabric", 65536, 16).gc, "G1");
        assert_eq!(tier(12288, 6), 2);
        assert!(system_memory_mb() > 0);
        assert!(cpu_threads() > 0);
    }
}
