use crate::error::Result;
use std::path::{Path, PathBuf};

pub const FLAG: &str = "--zip-sandbox";

pub fn command(instance_id: &str, game_dir: &Path, java: &Path, args: &[String]) -> Result<(tokio::process::Command, Option<std::fs::File>)> {
    let tmp = game_dir.join(".zip-tmp");
    std::fs::create_dir_all(&tmp)?;
    let mut full = vec![format!("-Djava.io.tmpdir={}", tmp.display()), "-XX:-UsePerfData".into()];
    for arg in args {
        let moved = ["-Djna.tmpdir=", "-Dio.netty.native.workdir=", "-Dorg.lwjgl.system.SharedLibraryExtractPath="].iter().find(|p| arg.starts_with(*p));
        full.push(match moved {
            Some(prefix) => format!("{prefix}{}", tmp.display()),
            None => arg.clone(),
        });
    }
    spawn(instance_id, game_dir, java, full)
}

fn java_home(java: &Path) -> Option<PathBuf> {
    java.parent()?.parent().map(Path::to_path_buf)
}

#[cfg(windows)]
fn spawn(instance_id: &str, game_dir: &Path, java: &Path, args: Vec<String>) -> Result<(tokio::process::Command, Option<std::fs::File>)> {
    let name: String = format!("zip.sandbox.{instance_id}").chars().map(|c| if c.is_ascii_alphanumeric() || c == '.' || c == '-' { c } else { '-' }).take(64).collect();
    let mut command = tokio::process::Command::new(std::env::current_exe()?);
    command.arg(FLAG).arg(name).arg(crate::storage::game_root()).arg(game_dir).arg(java).args(args);
    Ok((command, None))
}

#[cfg(target_os = "linux")]
fn spawn(_instance_id: &str, game_dir: &Path, java: &Path, args: Vec<String>) -> Result<(tokio::process::Command, Option<std::fs::File>)> {
    let ruleset = landlock::ruleset(game_dir, &crate::storage::game_root(), java_home(java).as_deref())?;
    let cache = game_dir.join(".cache");
    let mut command = tokio::process::Command::new(java);
    command.args(args).env("XDG_CACHE_HOME", &cache).env("__GL_SHADER_DISK_CACHE_PATH", cache.join("nvidia"));
    let fd = std::os::fd::AsRawFd::as_raw_fd(&ruleset);
    unsafe {
        command.pre_exec(move || landlock::restrict(fd));
    }
    Ok((command, Some(ruleset)))
}

#[cfg(not(any(windows, target_os = "linux")))]
fn spawn(_instance_id: &str, _game_dir: &Path, _java: &Path, _args: Vec<String>) -> Result<(tokio::process::Command, Option<std::fs::File>)> {
    Err(crate::error::Error::msg("The sandbox is not available on this system yet. Turn it off in the instance settings."))
}

#[cfg(target_os = "linux")]
mod landlock {
    use super::*;
    use crate::error::Error;
    use std::os::fd::{AsRawFd, FromRawFd};
    use std::os::unix::fs::OpenOptionsExt;

    const EXECUTE: u64 = 1;
    const WRITE_FILE: u64 = 1 << 1;
    const READ_FILE: u64 = 1 << 2;
    const READ_DIR: u64 = 1 << 3;
    const TRUNCATE: u64 = 1 << 14;
    const READ: u64 = EXECUTE | READ_FILE | READ_DIR;
    const FILE_ONLY: u64 = EXECUTE | WRITE_FILE | READ_FILE | TRUNCATE;

    #[repr(C)]
    struct Attr {
        handled_access_fs: u64,
    }

    #[repr(C, packed)]
    struct PathBeneath {
        allowed_access: u64,
        parent_fd: i32,
    }

    pub fn ruleset(game_dir: &Path, game_root: &Path, java_home: Option<&Path>) -> Result<std::fs::File> {
        let abi = unsafe { libc::syscall(libc::SYS_landlock_create_ruleset, std::ptr::null::<Attr>(), 0usize, 1u32) };
        if abi < 1 {
            return Err(Error::msg("The sandbox needs Linux 5.13 or newer with Landlock turned on. Turn it off in the instance settings."));
        }
        let mut handled = (1u64 << 13) - 1;
        if abi >= 2 {
            handled |= 1 << 13;
        }
        if abi >= 3 {
            handled |= TRUNCATE;
        }
        let attr = Attr { handled_access_fs: handled };
        let fd = unsafe { libc::syscall(libc::SYS_landlock_create_ruleset, &attr as *const Attr, std::mem::size_of::<Attr>(), 0u32) };
        if fd < 0 {
            return Err(Error::msg(format!("Could not start the sandbox: {}", std::io::Error::last_os_error())));
        }
        let ruleset = unsafe { std::fs::File::from_raw_fd(fd as i32) };
        let home = std::env::var_os("HOME").map(PathBuf::from).unwrap_or_default();
        let mut read: Vec<PathBuf> = ["/usr", "/lib", "/lib32", "/lib64", "/bin", "/sbin", "/etc", "/opt", "/nix", "/run", "/sys", "/proc", "/app", "/snap", "/var/lib/flatpak", "/tmp/.X11-unix"].iter().map(PathBuf::from).collect();
        read.extend([game_root.to_path_buf(), home.join(".Xauthority"), home.join(".config/pulse"), home.join(".icons"), home.join(".local/share/icons")]);
        read.extend(std::env::var_os("XAUTHORITY").map(PathBuf::from));
        read.extend(java_home.map(Path::to_path_buf));
        for path in &read {
            add(&ruleset, path, READ & handled);
        }
        for path in [game_dir, Path::new("/dev")] {
            add(&ruleset, path, handled);
        }
        Ok(ruleset)
    }

    fn add(ruleset: &std::fs::File, path: &Path, access: u64) {
        let Ok(file) = std::fs::OpenOptions::new().read(true).custom_flags(libc::O_PATH | libc::O_CLOEXEC).open(path) else { return };
        let dir = file.metadata().map(|m| m.is_dir()).unwrap_or(false);
        let rule = PathBeneath { allowed_access: if dir { access } else { access & FILE_ONLY }, parent_fd: file.as_raw_fd() };
        unsafe {
            libc::syscall(libc::SYS_landlock_add_rule, ruleset.as_raw_fd(), 1u32, &rule as *const PathBeneath, 0u32);
        }
    }

    pub fn restrict(fd: i32) -> std::io::Result<()> {
        unsafe {
            if libc::prctl(libc::PR_SET_NO_NEW_PRIVS, 1 as libc::c_ulong, 0 as libc::c_ulong, 0 as libc::c_ulong, 0 as libc::c_ulong) != 0 || libc::syscall(libc::SYS_landlock_restrict_self, fd, 0u32) != 0 {
                return Err(std::io::Error::last_os_error());
            }
        }
        Ok(())
    }
}

pub fn shim() -> Option<i32> {
    let args: Vec<std::ffi::OsString> = std::env::args_os().collect();
    if args.get(1).map(|a| a != FLAG).unwrap_or(true) {
        return None;
    }
    #[cfg(windows)]
    {
        if args.len() < 6 {
            return Some(2);
        }
        Some(match win::run(&args[2], Path::new(&args[3]), Path::new(&args[4]), Path::new(&args[5]), &args[6..]) {
            Ok(code) => code,
            Err(e) => {
                eprintln!("Zip sandbox: {e}");
                1
            }
        })
    }
    #[cfg(not(windows))]
    Some(2)
}

#[cfg(windows)]
mod win {
    use super::java_home;
    use std::ffi::{OsStr, OsString};
    use std::os::windows::ffi::OsStrExt;
    use std::path::Path;
    use std::ptr::{null, null_mut};
    use windows_sys::Win32::Foundation::*;
    use windows_sys::Win32::Security::Authorization::*;
    use windows_sys::Win32::Security::*;
    use windows_sys::Win32::Storage::FileSystem::*;
    use windows_sys::Win32::System::Console::*;
    use windows_sys::Win32::System::JobObjects::*;
    use windows_sys::Win32::System::SystemServices::{ACCESS_ALLOWED_ACE_TYPE, SECURITY_DESCRIPTOR_REVISION, SE_GROUP_LOGON_ID};
    use windows_sys::Win32::System::Threading::*;

    const SHARED: &str = "S-1-9-6517-1";
    const LIST: u32 = FILE_LIST_DIRECTORY | FILE_READ_ATTRIBUTES | FILE_TRAVERSE | SYNCHRONIZE;

    fn wide(s: impl AsRef<OsStr>) -> Vec<u16> {
        s.as_ref().encode_wide().chain(Some(0)).collect()
    }

    fn sid(text: &str) -> Result<PSID, String> {
        let mut sid = null_mut();
        if unsafe { ConvertStringSidToSidW(wide(text).as_ptr(), &mut sid) } == 0 {
            return Err(format!("bad sid {text}"));
        }
        Ok(sid)
    }

    fn instance_sid(name: &OsStr) -> Result<PSID, String> {
        let mut h: u64 = 0xcbf2_9ce4_8422_2325;
        for b in name.encode_wide() {
            h = (h ^ b as u64).wrapping_mul(0x100_0000_01b3);
        }
        sid(&format!("S-1-9-6517-2-{}-{}", h >> 32, h & 0xffff_ffff))
    }

    fn has(dacl: *const ACL, sid: PSID, mask: u32, flags: u8) -> bool {
        if dacl.is_null() {
            return true;
        }
        unsafe {
            for i in 0..(*dacl).AceCount as u32 {
                let mut ace = null_mut();
                if GetAce(dacl, i, &mut ace) == 0 {
                    continue;
                }
                let ace = &*(ace as *const ACCESS_ALLOWED_ACE);
                if ace.Header.AceType == ACCESS_ALLOWED_ACE_TYPE as u8 && ace.Header.AceFlags & flags == flags && ace.Mask & mask == mask && EqualSid(&ace.SidStart as *const u32 as PSID, sid) != 0 {
                    return true;
                }
            }
        }
        false
    }

    fn entry(sid: PSID, mask: u32, mode: ACCESS_MODE, inherit: u32) -> EXPLICIT_ACCESS_W {
        EXPLICIT_ACCESS_W {
            grfAccessPermissions: mask,
            grfAccessMode: mode,
            grfInheritance: inherit,
            Trustee: TRUSTEE_W { pMultipleTrustee: null_mut(), MultipleTrusteeOperation: NO_MULTIPLE_TRUSTEE, TrusteeForm: TRUSTEE_IS_SID, TrusteeType: TRUSTEE_IS_WELL_KNOWN_GROUP, ptstrName: sid as *mut u16 },
        }
    }

    fn grant(path: &Path, sid: PSID, mask: u32, deep: bool) -> Result<(), String> {
        let p = wide(path);
        let flags = if deep { (OBJECT_INHERIT_ACE | CONTAINER_INHERIT_ACE) as u8 } else { 0 };
        unsafe {
            let (mut dacl, mut sd) = (null_mut(), null_mut());
            if GetNamedSecurityInfoW(p.as_ptr(), SE_FILE_OBJECT, DACL_SECURITY_INFORMATION, null_mut(), null_mut(), &mut dacl, null_mut(), &mut sd) != 0 {
                return Err(format!("could not read access for {}", path.display()));
            }
            let mut result = Ok(());
            if !has(dacl, sid, mask, flags) {
                let add = entry(sid, mask, GRANT_ACCESS, if deep { SUB_CONTAINERS_AND_OBJECTS_INHERIT } else { NO_INHERITANCE });
                let mut next = null_mut();
                let failed = if SetEntriesInAclW(1, &add, dacl, &mut next) != 0 {
                    true
                } else if deep {
                    SetNamedSecurityInfoW(p.as_ptr(), SE_FILE_OBJECT, DACL_SECURITY_INFORMATION, null_mut(), null_mut(), next, null()) != 0
                } else {
                    let (mut control, mut revision) = (0u16, 0u32);
                    GetSecurityDescriptorControl(sd, &mut control, &mut revision);
                    let mut own: SECURITY_DESCRIPTOR = std::mem::zeroed();
                    let own_ptr = &mut own as *mut SECURITY_DESCRIPTOR as PSECURITY_DESCRIPTOR;
                    let keep = SE_DACL_AUTO_INHERITED | SE_DACL_PROTECTED;
                    InitializeSecurityDescriptor(own_ptr, SECURITY_DESCRIPTOR_REVISION);
                    SetSecurityDescriptorDacl(own_ptr, 1, next, 0);
                    SetSecurityDescriptorControl(own_ptr, keep, control & keep);
                    SetFileSecurityW(p.as_ptr(), DACL_SECURITY_INFORMATION, own_ptr) == 0
                };
                if failed {
                    result = Err(format!("could not give the sandbox access to {}", path.display()));
                }
                LocalFree(next as _);
            }
            LocalFree(sd as _);
            result
        }
    }

    fn open(path: &Path, shared: PSID) {
        for dir in path.ancestors().skip(1).filter(|d| d.parent().is_some()) {
            let _ = grant(dir, shared, LIST, false);
        }
    }

    fn info(token: HANDLE, class: TOKEN_INFORMATION_CLASS) -> Vec<u64> {
        let mut len = 0u32;
        unsafe {
            GetTokenInformation(token, class, null_mut(), 0, &mut len);
            let mut buffer = vec![0u64; len as usize / 8 + 1];
            GetTokenInformation(token, class, buffer.as_mut_ptr() as _, len, &mut len);
            buffer
        }
    }

    fn token(shared: PSID, instance: PSID) -> Result<HANDLE, String> {
        unsafe {
            let mut own = null_mut();
            if OpenProcessToken(GetCurrentProcess(), TOKEN_DUPLICATE | TOKEN_QUERY | TOKEN_ASSIGN_PRIMARY | TOKEN_ADJUST_DEFAULT, &mut own) == 0 {
                return Err("could not read the current user".into());
            }
            let user_info = info(own, TokenUser);
            let user = (*(user_info.as_ptr() as *const TOKEN_USER)).User.Sid;
            let group_info = info(own, TokenGroups);
            let groups = &*(group_info.as_ptr() as *const TOKEN_GROUPS);
            let logon = std::slice::from_raw_parts(groups.Groups.as_ptr(), groups.GroupCount as usize).iter().find(|g| g.Attributes & SE_GROUP_LOGON_ID as u32 != 0).map(|g| g.Sid);
            let restricted_code = sid("S-1-5-12")?;
            let mut restrict = vec![sid("S-1-1-0")?, sid("S-1-5-32-545")?, restricted_code, shared, instance];
            restrict.extend(logon);
            let restrict: Vec<SID_AND_ATTRIBUTES> = restrict.into_iter().map(|s| SID_AND_ATTRIBUTES { Sid: s, Attributes: 0 }).collect();
            let mut limited = null_mut();
            if CreateRestrictedToken(own, DISABLE_MAX_PRIVILEGE, 0, null(), 0, null(), restrict.len() as u32, restrict.as_ptr(), &mut limited) == 0 {
                return Err("could not create the sandbox token".into());
            }
            let mut owners = vec![user, sid("S-1-5-18")?, restricted_code, instance];
            owners.extend(logon);
            let entries: Vec<EXPLICIT_ACCESS_W> = owners.into_iter().map(|s| entry(s, GENERIC_ALL, SET_ACCESS, NO_INHERITANCE)).collect();
            let mut dacl = null_mut();
            if SetEntriesInAclW(entries.len() as u32, entries.as_ptr(), null(), &mut dacl) == 0 {
                let default = TOKEN_DEFAULT_DACL { DefaultDacl: dacl };
                SetTokenInformation(limited, TokenDefaultDacl, &default as *const _ as _, std::mem::size_of::<TOKEN_DEFAULT_DACL>() as u32);
            }
            CloseHandle(own);
            Ok(limited)
        }
    }

    fn quote(arg: &OsStr, out: &mut Vec<u16>) {
        let arg: Vec<u16> = arg.encode_wide().collect();
        if !arg.is_empty() && !arg.iter().any(|&c| c == b' ' as u16 || c == b'\t' as u16 || c == b'"' as u16) {
            out.extend(arg);
            return;
        }
        out.push(b'"' as u16);
        let mut slashes = 0;
        for c in arg {
            if c == b'\\' as u16 {
                slashes += 1;
            } else {
                if c == b'"' as u16 {
                    out.extend(std::iter::repeat(b'\\' as u16).take(slashes + 1));
                }
                slashes = 0;
            }
            out.push(c);
        }
        out.extend(std::iter::repeat(b'\\' as u16).take(slashes));
        out.push(b'"' as u16);
    }

    pub fn run(name: &OsStr, game_root: &Path, game_dir: &Path, java: &Path, args: &[OsString]) -> Result<i32, String> {
        let shared = sid(SHARED)?;
        let instance = instance_sid(name)?;
        let read = FILE_GENERIC_READ | FILE_GENERIC_EXECUTE;
        grant(game_dir, instance, FILE_ALL_ACCESS, true)?;
        grant(game_root, shared, read, true)?;
        open(game_dir, shared);
        open(game_root, shared);
        if let Some(home) = java_home(java).filter(|h| !h.starts_with(game_root)) {
            grant(&home, shared, read, true)?;
            open(&home, shared);
        }
        let tmp = game_dir.join(".zip-tmp");
        std::env::set_var("TMP", &tmp);
        std::env::set_var("TEMP", &tmp);
        let limited = token(shared, instance)?;
        let mut line = Vec::new();
        quote(java.as_os_str(), &mut line);
        for arg in args {
            line.push(b' ' as u16);
            quote(arg, &mut line);
        }
        line.push(0);
        unsafe {
            let mut info: STARTUPINFOW = std::mem::zeroed();
            info.cb = std::mem::size_of::<STARTUPINFOW>() as u32;
            info.dwFlags = STARTF_USESTDHANDLES;
            info.hStdInput = GetStdHandle(STD_INPUT_HANDLE);
            info.hStdOutput = GetStdHandle(STD_OUTPUT_HANDLE);
            info.hStdError = GetStdHandle(STD_ERROR_HANDLE);
            for h in [info.hStdInput, info.hStdOutput, info.hStdError] {
                SetHandleInformation(h, HANDLE_FLAG_INHERIT, HANDLE_FLAG_INHERIT);
            }
            let mut process: PROCESS_INFORMATION = std::mem::zeroed();
            let app = wide(java);
            let cwd = wide(game_dir);
            if CreateProcessAsUserW(limited, app.as_ptr(), line.as_mut_ptr(), null(), null(), 1, CREATE_SUSPENDED | CREATE_NO_WINDOW, null(), cwd.as_ptr(), &info, &mut process) == 0 {
                return Err(format!("could not start Java in the sandbox ({})", std::io::Error::last_os_error()));
            }
            let job = CreateJobObjectW(null(), null());
            let mut limits: JOBOBJECT_EXTENDED_LIMIT_INFORMATION = std::mem::zeroed();
            limits.BasicLimitInformation.LimitFlags = JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE;
            SetInformationJobObject(job, JobObjectExtendedLimitInformation, &limits as *const _ as _, std::mem::size_of::<JOBOBJECT_EXTENDED_LIMIT_INFORMATION>() as u32);
            AssignProcessToJobObject(job, process.hProcess);
            ResumeThread(process.hThread);
            CloseHandle(process.hThread);
            WaitForSingleObject(process.hProcess, INFINITE);
            let mut code = 1u32;
            GetExitCodeProcess(process.hProcess, &mut code);
            Ok(code as i32)
        }
    }
}
