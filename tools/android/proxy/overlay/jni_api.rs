//! ProxyService.java's natives.
use jni::{
    JNIEnv,
    objects::{JClass, JString},
    sys::{jint, jstring},
};

use crate::session::{self, Config};

fn string(env: &mut JNIEnv, s: &JString) -> String {
    env.get_string(s).map(Into::into).unwrap_or_default()
}

fn to_java(env: &mut JNIEnv, s: &str) -> jstring {
    env.new_string(s).map_or(std::ptr::null_mut(), |s| s.into_raw())
}

#[unsafe(no_mangle)]
#[allow(clippy::too_many_arguments)]
pub extern "system" fn Java_io_github_zhouwuqi_noitadroid_ProxyService_nativeJoin(
    mut env: JNIEnv,
    _: JClass,
    nickname: JString,
    address: JString,
    game: JString,
    saves: JString,
    data: JString,
    game_port: jint,
    language: JString,
) {
    session::join(Config {
        nickname: string(&mut env, &nickname),
        address: string(&mut env, &address),
        game: string(&mut env, &game).into(),
        saves: string(&mut env, &saves).into(),
        data: string(&mut env, &data).into(),
        game_port: game_port as u16,
        language: string(&mut env, &language),
    });
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_zhouwuqi_noitadroid_ProxyService_nativeLeave(_: JNIEnv, _: JClass) {
    session::leave();
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_zhouwuqi_noitadroid_ProxyService_nativeStatus(
    mut env: JNIEnv,
    _: JClass,
) -> jstring {
    let status = session::status();
    to_java(&mut env, &status)
}

/// "new", "continue", or "!" and what went wrong.
#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_zhouwuqi_noitadroid_ProxyService_nativePrepare(
    mut env: JNIEnv,
    _: JClass,
) -> jstring {
    let result = match session::prepare() {
        Ok(true) => "continue".to_string(),
        Ok(false) => "new".to_string(),
        Err(err) => format!("!{err:#}"),
    };
    to_java(&mut env, &result)
}
