//! Offline local-WiFi / LAN file sharing between PC (`rusty-file`) and Android (`rusty-file-android`).
//!
//! Security model:
//! - Strict private-LAN IP enforcement (rejects public/non-LAN IPs).
//! - Fresh 6-digit PIN per share session + per-IP brute-force lockout (5 attempts -> 60s lock).
//! - Explicit user approval required even after entering the correct PIN.
//! - Bearer session token required for all file operations, issued only after approval.
//! - Strict path canonicalization inside the shared root directory (blocks `..` traversal).

use std::collections::HashMap;
use std::fs;
use std::io::{BufRead, BufReader, Read, Write};
use std::net::{IpAddr, Ipv4Addr, SocketAddr, TcpListener, TcpStream, UdpSocket};
use std::path::{Component, Path, PathBuf};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex, OnceLock};
use std::time::{Duration, Instant, SystemTime, UNIX_EPOCH};

use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};

pub const DISCOVERY_PORT: u16 = 45454;
const MAX_PIN_ATTEMPTS: u32 = 5;
const LOCKOUT_SECS: u64 = 60;
const MAX_JSON_BODY: usize = 64 * 1024;
const MAX_UPLOAD_BYTES: u64 = 16 * 1024 * 1024 * 1024; // 16 GiB
const IO_CHUNK_BYTES: usize = 1024 * 1024; // 1 MiB high-speed WiFi LAN buffer

#[derive(Clone, Debug, Serialize, Deserialize, PartialEq, Eq)]
pub struct DiscoveredPeer {
    pub id: String,
    pub name: String,
    pub os: String,
    pub ip: String,
    pub port: u16,
    #[serde(skip)]
    pub last_seen: Option<Instant>,
}

#[derive(Clone, Debug, PartialEq, Eq)]
pub struct PendingRequest {
    pub device_id: String,
    pub device_name: String,
    pub ip: String,
    pub requested_at: Instant,
}

#[derive(Clone, Debug, PartialEq, Eq)]
pub enum ApprovalState {
    Pending,
    Approved(String),
    Rejected,
}

#[derive(Clone, Debug)]
pub struct ShareStatus {
    pub active: bool,
    pub port: u16,
    pub local_ips: Vec<String>,
    pub pin: String,
    pub shared_dir: PathBuf,
    pub pending: Vec<PendingRequest>,
    pub approved_count: usize,
    pub peers: Vec<DiscoveredPeer>,
}

#[derive(Debug, Serialize, Deserialize)]
struct DiscoveryPacket {
    v: u8,
    id: String,
    name: String,
    os: String,
    port: u16,
    sharing: bool,
}

#[derive(Debug, Serialize, Deserialize)]
pub struct RemoteEntry {
    pub name: String,
    pub is_dir: bool,
    pub size: u64,
}

#[derive(Debug, Deserialize)]
struct PairRequest {
    device_id: String,
    device_name: String,
    pin: String,
}

struct ServerState {
    device_id: String,
    device_name: String,
    pin: String,
    shared_dir: PathBuf,
    port: u16,
    running: Arc<AtomicBool>,
    failed_attempts: Mutex<HashMap<IpAddr, (u32, Option<Instant>)>>,
    approvals: Mutex<HashMap<String, (PendingRequest, ApprovalState)>>,
    tokens: Mutex<HashMap<String, String>>, // token -> device_id
}

struct GlobalManager {
    state: Mutex<Option<Arc<ServerState>>>,
    peers: Mutex<HashMap<String, DiscoveredPeer>>,
    discovery_started: AtomicBool,
    on_change: Mutex<Option<Box<dyn Fn() + Send + Sync>>>,
}

static MANAGER: OnceLock<GlobalManager> = OnceLock::new();

fn mgr() -> &'static GlobalManager {
    MANAGER.get_or_init(|| GlobalManager {
        state: Mutex::new(None),
        peers: Mutex::new(HashMap::new()),
        discovery_started: AtomicBool::new(false),
        on_change: Mutex::new(None),
    })
}

pub fn set_on_change(cb: impl Fn() + Send + Sync + 'static) {
    *mgr().on_change.lock().unwrap_or_else(|p| p.into_inner()) = Some(Box::new(cb));
}

fn notify_ui() {
    if let Some(cb) = mgr().on_change.lock().unwrap_or_else(|p| p.into_inner()).as_ref() {
        cb();
    }
}

/// Returns true only for loopback or RFC1918 / ULA / link-local private LAN addresses.
pub fn is_private_lan(ip: IpAddr) -> bool {
    match ip {
        IpAddr::V4(v4) => v4.is_loopback() || v4.is_private() || v4.is_link_local(),
        IpAddr::V6(v6) => {
            if v6.is_loopback() {
                return true;
            }
            let seg0 = v6.segments()[0];
            // fc00::/7 (ULA) or fe80::/10 (link-local)
            (seg0 & 0xfe00) == 0xfc00 || (seg0 & 0xffc0) == 0xfe80
        }
    }
}

/// Generates a random 6-digit PIN using OS-seeded hash entropy.
pub fn generate_pin() -> String {
    let nanos = SystemTime::now().duration_since(UNIX_EPOCH).unwrap_or_default().as_nanos();
    let pid = std::process::id() as u128;
    let mut h = Sha256::new();
    h.update(nanos.to_le_bytes());
    h.update(pid.to_le_bytes());
    let digest = h.finalize();
    let n = u32::from_le_bytes([digest[0], digest[1], digest[2], digest[3]]) % 1_000_000;
    format!("{n:06}")
}

fn generate_token(seed: &str) -> String {
    let nanos = SystemTime::now().duration_since(UNIX_EPOCH).unwrap_or_default().as_nanos();
    let mut h = Sha256::new();
    h.update(nanos.to_le_bytes());
    h.update(seed.as_bytes());
    let digest = h.finalize();
    digest.iter().map(|b| format!("{b:02x}")).collect()
}

fn device_id() -> String {
    static ID: OnceLock<String> = OnceLock::new();
    ID.get_or_init(|| {
        let host = std::env::var("COMPUTERNAME").unwrap_or_else(|_| "pc".into());
        generate_token(&format!("rf-pc-{host}"))[..16].to_string()
    })
    .clone()
}

/// Detects non-loopback local IPv4 addresses on this machine.
pub fn local_lan_ips() -> Vec<String> {
    let mut out = Vec::new();
    if let Ok(sock) = UdpSocket::bind("0.0.0.0:0") {
        // Connect UDP socket to a private/link address to learn the primary interface IP without sending packets.
        if sock.connect("192.168.1.1:80").is_ok()
            && let Ok(addr) = sock.local_addr()
            && !addr.ip().is_loopback()
        {
            out.push(addr.ip().to_string());
        }
    }
    if out.is_empty() {
        out.push("127.0.0.1".to_string());
    }
    out
}

/// Resolves `rel` safely inside `root`, rejecting any `..` traversal or escape.
pub fn safe_join(root: &Path, rel: &str) -> Result<PathBuf, &'static str> {
    if rel.contains('\0') {
        return Err("invalid path");
    }
    let clean_rel = rel.trim_start_matches(['/', '\\']);
    let mut candidate = root.to_path_buf();
    for comp in Path::new(clean_rel).components() {
        match comp {
            Component::Normal(p) => candidate.push(p),
            Component::CurDir => {}
            Component::ParentDir | Component::RootDir | Component::Prefix(_) => {
                return Err("path traversal blocked");
            }
        }
    }
    let canon_root = fs::canonicalize(root).map_err(|_| "shared folder unavailable")?;
    if candidate.exists() {
        let canon_cand = fs::canonicalize(&candidate).map_err(|_| "invalid path")?;
        if !canon_cand.starts_with(&canon_root) {
            return Err("path escapes shared root");
        }
        Ok(canon_cand)
    } else {
        // For new files/folders, verify parent exists inside root.
        let parent = candidate.parent().ok_or("invalid parent")?;
        let canon_parent = fs::canonicalize(parent).map_err(|_| "parent does not exist")?;
        if !canon_parent.starts_with(&canon_root) {
            return Err("path escapes shared root");
        }
        Ok(candidate)
    }
}

pub fn ensure_discovery_started() {
    if mgr().discovery_started.swap(true, Ordering::SeqCst) {
        return;
    }
    std::thread::Builder::new()
        .name("rf-lan-discovery".into())
        .spawn(|| {
            let Ok(sock) = UdpSocket::bind(("0.0.0.0", DISCOVERY_PORT)) else {
                return;
            };
            let _ = sock.set_broadcast(true);
            let _ = sock.set_read_timeout(Some(Duration::from_secs(1)));
            let mut buf = [0u8; 2048];
            let mut last_bcast = Instant::now() - Duration::from_secs(10);
            loop {
                if let Ok((n, src)) = sock.recv_from(&mut buf)
                    && is_private_lan(src.ip())
                    && let Ok(pkt) = serde_json::from_slice::<DiscoveryPacket>(&buf[..n])
                    && pkt.v == 1
                    && pkt.id != device_id()
                {
                    let mut peers = mgr().peers.lock().unwrap_or_else(|p| p.into_inner());
                    if pkt.sharing {
                        peers.insert(
                            pkt.id.clone(),
                            DiscoveredPeer {
                                id: pkt.id,
                                name: pkt.name,
                                os: pkt.os,
                                ip: src.ip().to_string(),
                                port: pkt.port,
                                last_seen: Some(Instant::now()),
                            },
                        );
                    } else {
                        peers.remove(&pkt.id);
                    }
                    notify_ui();
                }

                // Prune stale peers (> 10s without beacon)
                {
                    let mut peers = mgr().peers.lock().unwrap_or_else(|p| p.into_inner());
                    let before = peers.len();
                    peers.retain(|_, p| p.last_seen.is_some_and(|t| t.elapsed() < Duration::from_secs(10)));
                    if peers.len() != before {
                        notify_ui();
                    }
                }

                // Broadcast our own beacon every 2s if sharing is active
                if last_bcast.elapsed() >= Duration::from_secs(2) {
                    last_bcast = Instant::now();
                    let active = mgr().state.lock().unwrap_or_else(|p| p.into_inner()).clone();
                    if let Some(st) = active
                        && st.running.load(Ordering::Relaxed)
                    {
                        let pkt = DiscoveryPacket {
                            v: 1,
                            id: st.device_id.clone(),
                            name: st.device_name.clone(),
                            os: "windows".to_string(),
                            port: st.port,
                            sharing: true,
                        };
                        if let Ok(bytes) = serde_json::to_vec(&pkt) {
                            let _ = sock.send_to(&bytes, ("255.255.255.255", DISCOVERY_PORT));
                        }
                    }
                }
            }
        })
        .ok();
}

pub fn start_sharing(shared_dir: PathBuf, device_name: String) -> Result<ShareStatus, String> {
    stop_sharing();
    ensure_discovery_started();
    if !shared_dir.is_dir() {
        return Err("Selected shared path is not a folder".into());
    }
    let listener = TcpListener::bind("0.0.0.0:0").map_err(|e| format!("Could not bind LAN port: {e}"))?;
    let port = listener.local_addr().map_err(|e| e.to_string())?.port();
    let _ = listener.set_nonblocking(true);
    let running = Arc::new(AtomicBool::new(true));
    let state = Arc::new(ServerState {
        device_id: device_id(),
        device_name,
        pin: generate_pin(),
        shared_dir,
        port,
        running: running.clone(),
        failed_attempts: Mutex::new(HashMap::new()),
        approvals: Mutex::new(HashMap::new()),
        tokens: Mutex::new(HashMap::new()),
    });
    *mgr().state.lock().unwrap_or_else(|p| p.into_inner()) = Some(state.clone());

    std::thread::Builder::new()
        .name("rf-lan-http".into())
        .spawn(move || {
            while running.load(Ordering::Relaxed) {
                match listener.accept() {
                    Ok((stream, addr)) => {
                        if !is_private_lan(addr.ip()) {
                            drop(stream);
                            continue;
                        }
                        let st = state.clone();
                        std::thread::spawn(move || handle_client(stream, addr, &st));
                    }
                    Err(ref e) if e.kind() == std::io::ErrorKind::WouldBlock => {
                        std::thread::sleep(Duration::from_millis(50));
                    }
                    Err(_) => break,
                }
            }
        })
        .map_err(|e| e.to_string())?;

    notify_ui();
    Ok(status())
}

pub fn stop_sharing() {
    if let Some(st) = mgr().state.lock().unwrap_or_else(|p| p.into_inner()).take() {
        st.running.store(false, Ordering::SeqCst);
        // Broadcast sharing=false once
        if let Ok(sock) = UdpSocket::bind("0.0.0.0:0") {
            let _ = sock.set_broadcast(true);
            let pkt = DiscoveryPacket {
                v: 1,
                id: st.device_id.clone(),
                name: st.device_name.clone(),
                os: "windows".to_string(),
                port: st.port,
                sharing: false,
            };
            if let Ok(bytes) = serde_json::to_vec(&pkt) {
                let _ = sock.send_to(&bytes, ("255.255.255.255", DISCOVERY_PORT));
            }
        }
    }
    notify_ui();
}

pub fn approve_device(device_id: &str) {
    if let Some(st) = mgr().state.lock().unwrap_or_else(|p| p.into_inner()).as_ref() {
        let mut approvals = st.approvals.lock().unwrap_or_else(|p| p.into_inner());
        if let Some((_, slot)) = approvals.get_mut(device_id) {
            let tok = generate_token(device_id);
            st.tokens.lock().unwrap_or_else(|p| p.into_inner()).insert(tok.clone(), device_id.to_string());
            *slot = ApprovalState::Approved(tok);
        }
    }
    notify_ui();
}

pub fn reject_device(device_id: &str) {
    if let Some(st) = mgr().state.lock().unwrap_or_else(|p| p.into_inner()).as_ref() {
        let mut approvals = st.approvals.lock().unwrap_or_else(|p| p.into_inner());
        if let Some((_, slot)) = approvals.get_mut(device_id) {
            *slot = ApprovalState::Rejected;
        }
    }
    notify_ui();
}

pub fn status() -> ShareStatus {
    let peers: Vec<DiscoveredPeer> = mgr().peers.lock().unwrap_or_else(|p| p.into_inner()).values().cloned().collect();
    if let Some(st) = mgr().state.lock().unwrap_or_else(|p| p.into_inner()).as_ref() {
        let approvals = st.approvals.lock().unwrap_or_else(|p| p.into_inner());
        let pending = approvals
            .values()
            .filter_map(|(req, state)| matches!(state, ApprovalState::Pending).then(|| req.clone()))
            .collect();
        let approved_count = st.tokens.lock().unwrap_or_else(|p| p.into_inner()).len();
        ShareStatus {
            active: st.running.load(Ordering::Relaxed),
            port: st.port,
            local_ips: local_lan_ips(),
            pin: st.pin.clone(),
            shared_dir: st.shared_dir.clone(),
            pending,
            approved_count,
            peers,
        }
    } else {
        ShareStatus {
            active: false,
            port: 0,
            local_ips: local_lan_ips(),
            pin: String::new(),
            shared_dir: PathBuf::new(),
            pending: Vec::new(),
            approved_count: 0,
            peers,
        }
    }
}

fn handle_client(mut stream: TcpStream, addr: SocketAddr, st: &ServerState) {
    let _ = stream.set_nodelay(true);
    let _ = stream.set_read_timeout(Some(Duration::from_secs(60)));
    let _ = stream.set_write_timeout(Some(Duration::from_secs(60)));
    let mut reader = BufReader::with_capacity(IO_CHUNK_BYTES, match stream.try_clone() {
        Ok(s) => s,
        Err(_) => return,
    });

    let mut request_line = String::new();
    if reader.read_line(&mut request_line).unwrap_or(0) == 0 {
        return;
    }
    let parts: Vec<&str> = request_line.trim().split_whitespace().collect();
    if parts.len() < 2 {
        return;
    }
    let method = parts[0];
    let full_path = parts[1];

    let mut headers = HashMap::new();
    loop {
        let mut line = String::new();
        if reader.read_line(&mut line).unwrap_or(0) == 0 || line == "\r\n" || line == "\n" {
            break;
        }
        if let Some((k, v)) = line.split_once(':') {
            headers.insert(k.trim().to_ascii_lowercase(), v.trim().to_string());
        }
    }

    let (path, query) = full_path.split_once('?').unwrap_or((full_path, ""));
    let content_len: usize = headers.get("content-length").and_then(|v| v.parse().ok()).unwrap_or(0);

    match (method, path) {
        ("POST", "/api/pair") => {
            if content_len > MAX_JSON_BODY {
                return write_json(&mut stream, 413, r#"{"error":"too large"}"#);
            }
            let mut body = vec![0u8; content_len];
            if reader.read_exact(&mut body).is_err() {
                return write_json(&mut stream, 400, r#"{"error":"bad body"}"#);
            }
            let Ok(req) = serde_json::from_slice::<PairRequest>(&body) else {
                return write_json(&mut stream, 400, r#"{"error":"invalid json"}"#);
            };
            // Check rate limit
            {
                let mut fails = st.failed_attempts.lock().unwrap_or_else(|p| p.into_inner());
                if let Some((count, locked_at)) = fails.get(&addr.ip())
                    && *count >= MAX_PIN_ATTEMPTS
                    && locked_at.is_some_and(|t| t.elapsed() < Duration::from_secs(LOCKOUT_SECS))
                {
                    return write_json(&mut stream, 429, r#"{"error":"too many wrong PIN attempts, wait 60s"}"#);
                }
                if req.pin.trim() != st.pin {
                    let entry = fails.entry(addr.ip()).or_insert((0, None));
                    entry.0 += 1;
                    if entry.0 >= MAX_PIN_ATTEMPTS {
                        entry.1 = Some(Instant::now());
                    }
                    return write_json(&mut stream, 403, r#"{"error":"wrong PIN"}"#);
                }
                fails.remove(&addr.ip());
            }
            let pending = PendingRequest {
                device_id: req.device_id.clone(),
                device_name: req.device_name,
                ip: addr.ip().to_string(),
                requested_at: Instant::now(),
            };
            st.approvals.lock().unwrap_or_else(|p| p.into_inner()).insert(req.device_id, (pending, ApprovalState::Pending));
            notify_ui();
            write_json(&mut stream, 200, r#"{"status":"pending"}"#);
        }
        ("GET", "/api/poll") => {
            let dev_id = query_param(query, "device_id").unwrap_or_default();
            let approvals = st.approvals.lock().unwrap_or_else(|p| p.into_inner());
            match approvals.get(&dev_id).map(|(_, s)| s) {
                Some(ApprovalState::Pending) => write_json(&mut stream, 200, r#"{"status":"pending"}"#),
                Some(ApprovalState::Approved(tok)) => {
                    let body = serde_json::json!({ "status": "approved", "token": tok }).to_string();
                    write_json(&mut stream, 200, &body);
                }
                Some(ApprovalState::Rejected) | None => write_json(&mut stream, 200, r#"{"status":"rejected"}"#),
            }
        }
        ("GET", "/api/list") => {
            if !authorized(&headers, st) {
                return write_json(&mut stream, 401, r#"{"error":"unauthorized"}"#);
            }
            let rel = query_param(query, "path").unwrap_or_default();
            let Ok(target) = safe_join(&st.shared_dir, &rel) else {
                return write_json(&mut stream, 403, r#"{"error":"invalid path"}"#);
            };
            let Ok(rd) = fs::read_dir(&target) else {
                return write_json(&mut stream, 404, r#"{"error":"not a directory"}"#);
            };
            let mut entries = Vec::new();
            for item in rd.flatten() {
                let meta = item.metadata();
                let is_dir = meta.as_ref().map(|m| m.is_dir()).unwrap_or(false);
                let size = meta.as_ref().map(|m| if is_dir { 0 } else { m.len() }).unwrap_or(0);
                entries.push(RemoteEntry {
                    name: item.file_name().to_string_lossy().into_owned(),
                    is_dir,
                    size,
                });
            }
            entries.sort_by(|a, b| b.is_dir.cmp(&a.is_dir).then_with(|| a.name.to_lowercase().cmp(&b.name.to_lowercase())));
            let body = serde_json::json!({ "path": rel, "entries": entries }).to_string();
            write_json(&mut stream, 200, &body);
        }
        ("GET", "/api/download") => {
            if !authorized(&headers, st) {
                return write_json(&mut stream, 401, r#"{"error":"unauthorized"}"#);
            }
            let rel = query_param(query, "path").unwrap_or_default();
            let Ok(target) = safe_join(&st.shared_dir, &rel) else {
                return write_json(&mut stream, 403, r#"{"error":"invalid path"}"#);
            };
            let Ok(mut file) = fs::File::open(&target) else {
                return write_json(&mut stream, 404, r#"{"error":"file not found"}"#);
            };
            let len = file.metadata().map(|m| m.len()).unwrap_or(0);
            let head = format!("HTTP/1.1 200 OK\r\nContent-Type: application/octet-stream\r\nContent-Length: {len}\r\nConnection: close\r\n\r\n");
            if stream.write_all(head.as_bytes()).is_err() {
                return;
            }
            let mut buf = vec![0u8; IO_CHUNK_BYTES];
            loop {
                match file.read(&mut buf) {
                    Ok(0) | Err(_) => break,
                    Ok(n) => {
                        if stream.write_all(&buf[..n]).is_err() {
                            break;
                        }
                    }
                }
            }
        }
        ("POST", "/api/upload") => {
            if !authorized(&headers, st) {
                return write_json(&mut stream, 401, r#"{"error":"unauthorized"}"#);
            }
            let dir_rel = query_param(query, "path").unwrap_or_default();
            let name = query_param(query, "name").unwrap_or_default();
            if name.is_empty() || name.contains(['/', '\\', '\0']) || name == "." || name == ".." {
                return write_json(&mut stream, 400, r#"{"error":"invalid filename"}"#);
            }
            let total_len: u64 = headers.get("content-length").and_then(|v| v.parse().ok()).unwrap_or(0);
            if total_len > MAX_UPLOAD_BYTES {
                return write_json(&mut stream, 413, r#"{"error":"file too large"}"#);
            }
            let Ok(dir_path) = safe_join(&st.shared_dir, &dir_rel) else {
                return write_json(&mut stream, 403, r#"{"error":"invalid target folder"}"#);
            };
            let dest = dir_path.join(&name);
            let Ok(out) = fs::File::create(&dest) else {
                return write_json(&mut stream, 500, r#"{"error":"cannot create file"}"#);
            };
            let mut writer = std::io::BufWriter::with_capacity(IO_CHUNK_BYTES, out);
            let mut limited = reader.take(total_len);
            if std::io::copy(&mut limited, &mut writer).is_err() || writer.flush().is_err() {
                let _ = fs::remove_file(&dest);
                return write_json(&mut stream, 500, r#"{"error":"upload failed"}"#);
            }
            write_json(&mut stream, 200, r#"{"status":"uploaded"}"#);
        }
        ("POST", "/api/mkdir") => {
            if !authorized(&headers, st) {
                return write_json(&mut stream, 401, r#"{"error":"unauthorized"}"#);
            }
            let rel = query_param(query, "path").unwrap_or_default();
            let Ok(target) = safe_join(&st.shared_dir, &rel) else {
                return write_json(&mut stream, 403, r#"{"error":"invalid path"}"#);
            };
            if fs::create_dir_all(&target).is_err() {
                return write_json(&mut stream, 500, r#"{"error":"mkdir failed"}"#);
            }
            write_json(&mut stream, 200, r#"{"status":"created"}"#);
        }
        _ => write_json(&mut stream, 404, r#"{"error":"not found"}"#),
    }
}

fn authorized(headers: &HashMap<String, String>, st: &ServerState) -> bool {
    let Some(auth) = headers.get("authorization") else { return false };
    let Some(tok) = auth.strip_prefix("Bearer ") else { return false };
    st.tokens.lock().unwrap_or_else(|p| p.into_inner()).contains_key(tok.trim())
}

fn write_json(stream: &mut TcpStream, code: u16, body: &str) {
    let reason = match code {
        200 => "OK",
        400 => "Bad Request",
        401 => "Unauthorized",
        403 => "Forbidden",
        404 => "Not Found",
        413 => "Payload Too Large",
        429 => "Too Many Requests",
        _ => "Error",
    };
    let resp = format!("HTTP/1.1 {code} {reason}\r\nContent-Type: application/json\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{body}", body.len());
    let _ = stream.write_all(resp.as_bytes());
}

fn query_param(query: &str, key: &str) -> Option<String> {
    for pair in query.split('&') {
        if let Some((k, v)) = pair.split_once('=')
            && k == key
        {
            return Some(percent_decode(v));
        }
    }
    None
}

fn percent_decode(s: &str) -> String {
    let bytes = s.as_bytes();
    let mut out = Vec::with_capacity(bytes.len());
    let mut i = 0;
    while i < bytes.len() {
        if bytes[i] == b'%'
            && i + 2 < bytes.len()
            && let Ok(b) = u8::from_str_radix(&s[i + 1..i + 3], 16)
        {
            out.push(b);
            i += 3;
            continue;
        }
        if bytes[i] == b'+' {
            out.push(b' ');
        } else {
            out.push(bytes[i]);
        }
        i += 1;
    }
    String::from_utf8_lossy(&out).into_owned()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn private_lan_allows_only_local_ranges() {
        assert!(is_private_lan("127.0.0.1".parse().unwrap()));
        assert!(is_private_lan("192.168.1.50".parse().unwrap()));
        assert!(is_private_lan("10.0.0.5".parse().unwrap()));
        assert!(is_private_lan("172.16.5.4".parse().unwrap()));
        assert!(!is_private_lan("8.8.8.8".parse().unwrap()));
        assert!(!is_private_lan("1.1.1.1".parse().unwrap()));
    }

    #[test]
    fn safe_join_blocks_traversal() {
        let dir = std::env::temp_dir().join(format!("rf_lan_test_{}", std::process::id()));
        let _ = fs::create_dir_all(dir.join("sub"));
        assert!(safe_join(&dir, "sub").is_ok());
        assert!(safe_join(&dir, "../etc/passwd").is_err());
        assert!(safe_join(&dir, "sub/../../outside").is_err());
        let _ = fs::remove_dir_all(&dir);
    }
}
