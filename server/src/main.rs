use std::sync::Arc;

use axum::{
    Json, Router,
    extract::{FromRequestParts, Path, Query, State},
    http::{StatusCode, header::AUTHORIZATION, request::Parts},
    routing::{get, put},
};
use jsonwebtoken::{Algorithm, DecodingKey, Validation, decode, decode_header, jwk::JwkSet};
use serde::{Deserialize, Serialize};
use sqlx::PgPool;

const WORDS_PER_DAY: i32 = 20; // 1000 words -> 50 days

struct App {
    db: PgPool,
    jwks: JwkSet,
    validation: Validation,
}
type AppState = State<Arc<App>>;

fn db_err(e: sqlx::Error) -> StatusCode {
    eprintln!("db error: {e}");
    StatusCode::INTERNAL_SERVER_ERROR
}

/// Supabase Auth access token 에서 꺼낸 user id (auth.users.id)
struct User(String);

#[derive(Deserialize)]
struct Claims {
    sub: String,
}

impl FromRequestParts<Arc<App>> for User {
    type Rejection = StatusCode;

    async fn from_request_parts(parts: &mut Parts, app: &Arc<App>) -> Result<Self, StatusCode> {
        let token = parts
            .headers
            .get(AUTHORIZATION)
            .and_then(|v| v.to_str().ok())
            .and_then(|v| v.strip_prefix("Bearer "))
            .ok_or(StatusCode::UNAUTHORIZED)?;
        let header = decode_header(token).map_err(|_| StatusCode::UNAUTHORIZED)?;
        // 비대칭 키만 허용. 키 종류(EC/RSA)와 alg 불일치는 jsonwebtoken 이 거부함.
        if !matches!(header.alg, Algorithm::ES256 | Algorithm::RS256) {
            return Err(StatusCode::UNAUTHORIZED);
        }
        let jwk = header.kid.as_deref().and_then(|k| app.jwks.find(k)).ok_or(StatusCode::UNAUTHORIZED)?;
        let key = DecodingKey::from_jwk(jwk).map_err(|_| StatusCode::UNAUTHORIZED)?;
        let mut validation = app.validation.clone();
        validation.algorithms = vec![header.alg];
        let data = decode::<Claims>(token, &key, &validation).map_err(|_| StatusCode::UNAUTHORIZED)?;
        Ok(User(data.claims.sub))
    }
}

#[derive(Serialize, sqlx::FromRow)]
struct Word {
    id: i32,
    word: String,
    pos: String,
    meaning: String,
    synonyms: serde_json::Value,
    collocations: Vec<String>,
}

#[derive(Deserialize)]
struct DayQuery {
    day: i32,
    #[serde(default = "default_kind")]
    kind: String,
}
fn default_kind() -> String {
    "word".into()
}

async fn words(State(app): AppState, Query(q): Query<DayQuery>) -> Result<Json<Vec<Word>>, StatusCode> {
    sqlx::query_as("SELECT * FROM words WHERE kind = $1 ORDER BY id OFFSET $2 LIMIT $3")
        .bind(q.kind)
        .bind(i64::from((q.day.max(1) - 1) * WORDS_PER_DAY))
        .bind(i64::from(WORDS_PER_DAY))
        .fetch_all(&app.db)
        .await
        .map(Json)
        .map_err(db_err)
}

/// 탭별 항목 수 [kind, count]
async fn kinds(State(app): AppState) -> Result<Json<Vec<(String, i64)>>, StatusCode> {
    sqlx::query_as("SELECT kind, count(*) FROM words GROUP BY kind")
        .fetch_all(&app.db)
        .await
        .map(Json)
        .map_err(db_err)
}

/// 외운 단어 id 목록
async fn progress(State(app): AppState, User(uid): User) -> Result<Json<Vec<i32>>, StatusCode> {
    sqlx::query_scalar("SELECT word_id FROM progress WHERE user_id = $1::uuid ORDER BY word_id")
        .bind(uid)
        .fetch_all(&app.db)
        .await
        .map(Json)
        .map_err(db_err)
}

async fn mark(State(app): AppState, User(uid): User, Path(id): Path<i32>) -> Result<StatusCode, StatusCode> {
    sqlx::query("INSERT INTO progress (user_id, word_id) VALUES ($1::uuid, $2) ON CONFLICT DO NOTHING")
        .bind(uid)
        .bind(id)
        .execute(&app.db)
        .await
        .map(|_| StatusCode::NO_CONTENT)
        .map_err(db_err)
}

async fn unmark(State(app): AppState, User(uid): User, Path(id): Path<i32>) -> Result<StatusCode, StatusCode> {
    sqlx::query("DELETE FROM progress WHERE user_id = $1::uuid AND word_id = $2")
        .bind(uid)
        .bind(id)
        .execute(&app.db)
        .await
        .map(|_| StatusCode::NO_CONTENT)
        .map_err(db_err)
}

/// 틀린 단어 [word_id, 틀린 횟수] 목록
async fn mistakes(State(app): AppState, User(uid): User) -> Result<Json<Vec<(i32, i32)>>, StatusCode> {
    sqlx::query_as("SELECT word_id, count FROM mistakes WHERE user_id = $1::uuid ORDER BY word_id")
        .bind(uid)
        .fetch_all(&app.db)
        .await
        .map(Json)
        .map_err(db_err)
}

async fn miss(State(app): AppState, User(uid): User, Path(id): Path<i32>) -> Result<StatusCode, StatusCode> {
    sqlx::query(
        "INSERT INTO mistakes (user_id, word_id) VALUES ($1::uuid, $2)
         ON CONFLICT (user_id, word_id) DO UPDATE SET count = mistakes.count + 1, updated_at = now()",
    )
    .bind(uid)
    .bind(id)
    .execute(&app.db)
    .await
    .map(|_| StatusCode::NO_CONTENT)
    .map_err(db_err)
}

async fn unmiss(State(app): AppState, User(uid): User, Path(id): Path<i32>) -> Result<StatusCode, StatusCode> {
    sqlx::query("DELETE FROM mistakes WHERE user_id = $1::uuid AND word_id = $2")
        .bind(uid)
        .bind(id)
        .execute(&app.db)
        .await
        .map(|_| StatusCode::NO_CONTENT)
        .map_err(db_err)
}

#[tokio::main]
async fn main() {
    let env = |k: &str| std::env::var(k).unwrap_or_else(|_| panic!("{k} must be set"));
    let supabase_url = env("SUPABASE_URL");

    // ponytail: JWKS 는 시작할 때 한 번만 받음. Supabase 에서 서명 키를 교체(rotate)하면 서버 재시작 필요.
    let jwks: JwkSet = reqwest::get(format!("{supabase_url}/auth/v1/.well-known/jwks.json"))
        .await
        .and_then(|r| r.error_for_status())
        .expect("JWKS fetch failed")
        .json()
        .await
        .expect("JWKS parse failed");
    assert!(
        !jwks.keys.is_empty(),
        "JWKS is empty: Supabase 대시보드 > Settings > JWT Keys 에서 비대칭 서명 키(JWT Signing Keys)로 전환하세요"
    );

    let mut validation = Validation::new(Algorithm::ES256); // alg 는 요청마다 토큰 헤더 기준으로 덮어씀
    validation.set_audience(&["authenticated"]);
    validation.set_issuer(&[format!("{supabase_url}/auth/v1")]);

    let db = PgPool::connect(&env("DATABASE_URL")).await.expect("db connect failed");
    sqlx::migrate!().run(&db).await.expect("migration failed");

    let app = Router::new()
        .route("/api/words", get(words))
        .route("/api/kinds", get(kinds))
        .route("/api/progress", get(progress))
        .route("/api/progress/{id}", put(mark).delete(unmark))
        .route("/api/mistakes", get(mistakes))
        .route("/api/mistakes/{id}", put(miss).delete(unmiss))
        .with_state(Arc::new(App { db, jwks, validation }));
    let listener = tokio::net::TcpListener::bind("0.0.0.0:3000").await.unwrap();
    println!("listening on :3000");
    axum::serve(listener, app).await.unwrap();
}
