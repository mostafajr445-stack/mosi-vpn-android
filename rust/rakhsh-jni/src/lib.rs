use jni::objects::{JClass, JString};
use jni::sys::jint;
use jni::JNIEnv;
use std::path::Path;
use std::sync::Mutex;

/// The tokio runtime that owns the embedded rakhsh entry.
static RUNTIME: Mutex<Option<tokio::runtime::Runtime>> = Mutex::new(None);

/// Start the embedded rakhsh entry from a TOML config file.
///
/// Returns 0 when the runtime was started, a negative value on failure.
/// The entry runs on a background thread of the runtime; the SOCKS/HTTP
/// inbound becomes reachable once it is up (the app probes 127.0.0.1:1080).
#[no_mangle]
pub extern "system" fn Java_com_rakhsh_vpn_NativeBridge_nativeStart(
    mut env: JNIEnv,
    _class: JClass,
    config_path: JString,
) -> jint {
    let path: String = match env.get_string(&config_path) {
        Ok(s) => s.into(),
        Err(_) => return -2,
    };

    let mut guard = match RUNTIME.lock() {
        Ok(g) => g,
        Err(_) => return -3,
    };
    if guard.is_some() {
        return 0;
    }

    let rt = match tokio::runtime::Builder::new_multi_thread()
        .worker_threads(2)
        .enable_all()
        .thread_name("rakhsh")
        .build()
    {
        Ok(rt) => rt,
        Err(_) => return -4,
    };

    let handle = rt.handle().clone();
    handle.spawn(async move {
        if let Err(err) = rakhsh::cli::run_config_path(Path::new(&path)).await {
            eprintln!("rakhsh entry exited: {err}");
        }
    });

    *guard = Some(rt);
    0
}

/// Stop the embedded entry by shutting its runtime down.
#[no_mangle]
pub extern "system" fn Java_com_rakhsh_vpn_NativeBridge_nativeStop(
    _env: JNIEnv,
    _class: JClass,
) -> jint {
    if let Ok(mut guard) = RUNTIME.lock() {
        if let Some(rt) = guard.take() {
            rt.shutdown_background();
        }
    }
    0
}
