"""Baza SQLite serwera – ten sam model danych co aplikacja (Room).

Zgodność z aplikacją:
  * identyfikatory to UUID (tekst) nadawane przez telefon,
  * kwoty w groszach (INTEGER), daty jako milisekundy od 1970 (INTEGER),
  * miękkie usuwanie: deletedAt zamiast DELETE,
  * nazwy kolumn identyczne jak w encjach Room (np. iconName, is_builtin, createdAt).

Dodatkowe kolumny tylko po stronie serwera:
  * owner_id            – właściciel wiersza (zalogowany użytkownik); dane użytkowników są rozdzielone,
  * server_modified_at  – numer kolejnej zmiany (licznik), po którym aplikacja pobiera nowości.
"""
import sqlite3
import time
from pathlib import Path

from passwords import hash_password

# Nowa nazwa pliku – stara baza (expenses.db) miała inny schemat
DB_PATH = Path(__file__).parent / "expense_tracker_server.db"

# Konto testowe "admin". Ma to samo id co lokalny użytkownik testowy aplikacji (MainActivity),
# dzięki czemu dane zapisane już w telefonie po zalogowaniu od razu trafiają na to konto.
ADMIN_ID = "test-user-123"
ADMIN_EMAIL = "admin@local"
ADMIN_PASSWORD = "admin123"
ADMIN_NAME = "Admin"

# Tabele synchronizowane z aplikacją: klucz (bez owner_id) i kolumny w kolejności jak w Room.
# Kolejność słownika = kolejność zapisu (kategorie przed produktami, produkty przed wydatkami).
SYNC_TABLES = {
    "categories": {
        "key": ["id"],
        "columns": ["id", "name", "iconName", "is_builtin", "user_id",
                    "createdAt", "updatedAt", "deletedAt"],
        "booleans": ["is_builtin"],
    },
    "products": {
        "key": ["id"],
        "columns": ["id", "name", "name_key", "user_id", "category_id",
                    "createdAt", "updatedAt", "deletedAt"],
        "booleans": [],
    },
    "expenses": {
        "key": ["id"],
        "columns": ["id", "product_id", "user_id", "quantity", "amount", "date",
                    "createdAt", "updatedAt", "deletedAt"],
        "booleans": [],
    },
    "budgets": {
        "key": ["month"],
        "columns": ["user_id", "month", "amount", "updatedAt", "deletedAt"],
        "booleans": [],
    },
    "recurring_payments": {
        "key": ["id"],
        "columns": ["id", "user_id", "category_id", "name", "amount", "frequency",
                    "start_date", "next_due_date", "last_paid_date",
                    "createdAt", "updatedAt", "deletedAt"],
        "booleans": [],
    },
}


def now_ms() -> int:
    return int(time.time() * 1000)


def get_conn(db_path: Path = DB_PATH) -> sqlite3.Connection:
    # check_same_thread=False: FastAPI obsługuje żądania w różnych wątkach.
    # timeout: jeśli baza jest chwilowo zajęta, czekaj do 10 s zamiast rzucać błąd.
    conn = sqlite3.connect(db_path, check_same_thread=False, timeout=10)
    conn.row_factory = sqlite3.Row
    conn.execute("PRAGMA foreign_keys = ON")
    return conn


SCHEMA = """
CREATE TABLE IF NOT EXISTS meta (
    key   TEXT PRIMARY KEY,
    value INTEGER NOT NULL
);
INSERT OR IGNORE INTO meta (key, value) VALUES ('seq', 0);

CREATE TABLE IF NOT EXISTS users (
    id            TEXT PRIMARY KEY,                -- UUID (admin: test-user-123)
    email         TEXT NOT NULL UNIQUE COLLATE NOCASE,
    displayName   TEXT NOT NULL,
    password_hash TEXT NOT NULL,
    is_admin      INTEGER NOT NULL DEFAULT 0,
    isActive      INTEGER NOT NULL DEFAULT 1,
    createdAt     INTEGER NOT NULL,
    updatedAt     INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS categories (
    owner_id           TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    id                 TEXT NOT NULL,
    name               TEXT NOT NULL,
    iconName           TEXT NOT NULL DEFAULT 'category',
    is_builtin         INTEGER NOT NULL DEFAULT 0,
    user_id            TEXT,
    createdAt          INTEGER NOT NULL,
    updatedAt          INTEGER NOT NULL,
    deletedAt          INTEGER,
    server_modified_at INTEGER NOT NULL,
    PRIMARY KEY (owner_id, id)
);

CREATE TABLE IF NOT EXISTS products (
    owner_id           TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    id                 TEXT NOT NULL,
    name               TEXT NOT NULL,
    name_key           TEXT NOT NULL,
    user_id            TEXT NOT NULL,
    category_id        TEXT NOT NULL,
    createdAt          INTEGER NOT NULL,
    updatedAt          INTEGER NOT NULL,
    deletedAt          INTEGER,
    server_modified_at INTEGER NOT NULL,
    PRIMARY KEY (owner_id, id)
);

CREATE TABLE IF NOT EXISTS expenses (
    owner_id           TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    id                 TEXT NOT NULL,
    product_id         TEXT NOT NULL,
    user_id            TEXT NOT NULL,
    quantity           REAL NOT NULL,
    amount             INTEGER NOT NULL,           -- grosze
    date               INTEGER NOT NULL,           -- ms od 1970
    createdAt          INTEGER NOT NULL,
    updatedAt          INTEGER NOT NULL,
    deletedAt          INTEGER,
    server_modified_at INTEGER NOT NULL,
    PRIMARY KEY (owner_id, id)
);

CREATE TABLE IF NOT EXISTS budgets (
    owner_id           TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    user_id            TEXT NOT NULL,
    month              TEXT NOT NULL,              -- yyyy-MM
    amount             INTEGER NOT NULL,           -- grosze
    updatedAt          INTEGER NOT NULL,
    deletedAt          INTEGER,
    server_modified_at INTEGER NOT NULL,
    PRIMARY KEY (owner_id, month)
);

CREATE TABLE IF NOT EXISTS recurring_payments (
    owner_id           TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    id                 TEXT NOT NULL,
    user_id            TEXT NOT NULL,
    category_id        TEXT NOT NULL,
    name               TEXT NOT NULL,
    amount             INTEGER NOT NULL,           -- grosze
    frequency          TEXT NOT NULL,              -- WEEKLY / MONTHLY / QUARTERLY / YEARLY
    start_date         INTEGER NOT NULL,
    next_due_date      INTEGER NOT NULL,
    last_paid_date     INTEGER,
    createdAt          INTEGER NOT NULL,
    updatedAt          INTEGER NOT NULL,
    deletedAt          INTEGER,
    server_modified_at INTEGER NOT NULL,
    PRIMARY KEY (owner_id, id)
);

-- Zdjęcia paragonów wysłane na serwer
CREATE TABLE IF NOT EXISTS receipts (
    id         INTEGER PRIMARY KEY AUTOINCREMENT,
    owner_id   TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    image_path TEXT NOT NULL,                      -- nazwa pliku w folderze uploads/
    created_at INTEGER NOT NULL
);

-- Licznik użyć AI na użytkownika i dzień (limit kosztów)
CREATE TABLE IF NOT EXISTS ai_usage (
    owner_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    day      TEXT NOT NULL,                        -- yyyy-MM-dd
    count    INTEGER NOT NULL DEFAULT 0,
    PRIMARY KEY (owner_id, day)
);

CREATE INDEX IF NOT EXISTS idx_categories_mod ON categories(owner_id, server_modified_at);
CREATE INDEX IF NOT EXISTS idx_products_mod   ON products(owner_id, server_modified_at);
CREATE INDEX IF NOT EXISTS idx_expenses_mod   ON expenses(owner_id, server_modified_at);
CREATE INDEX IF NOT EXISTS idx_expenses_date  ON expenses(owner_id, date);
CREATE INDEX IF NOT EXISTS idx_budgets_mod    ON budgets(owner_id, server_modified_at);
CREATE INDEX IF NOT EXISTS idx_recurring_mod  ON recurring_payments(owner_id, server_modified_at);
"""


def init_db(db_path: Path = DB_PATH) -> None:
    conn = get_conn(db_path)
    try:
        conn.execute("PRAGMA journal_mode = WAL")  # równoległe odczyty podczas zapisu
        conn.executescript(SCHEMA)
        ensure_admin(conn)
        conn.commit()
    finally:
        conn.close()


def ensure_admin(conn: sqlite3.Connection) -> None:
    """Zakłada konto testowe admin@local / admin123, jeśli go jeszcze nie ma."""
    if conn.execute("SELECT 1 FROM users WHERE id = ?", (ADMIN_ID,)).fetchone():
        return
    ts = now_ms()
    conn.execute(
        """INSERT INTO users (id, email, displayName, password_hash, is_admin, isActive, createdAt, updatedAt)
           VALUES (?, ?, ?, ?, 1, 1, ?, ?)""",
        (ADMIN_ID, ADMIN_EMAIL, ADMIN_NAME, hash_password(ADMIN_PASSWORD), ts, ts),
    )


def next_seq(conn: sqlite3.Connection) -> int:
    """Kolejny numer zmiany. Licznik zamiast zegara: brak problemów z tą samą milisekundą."""
    conn.execute("UPDATE meta SET value = value + 1 WHERE key = 'seq'")
    return conn.execute("SELECT value FROM meta WHERE key = 'seq'").fetchone()["value"]


def current_seq(conn: sqlite3.Connection) -> int:
    return conn.execute("SELECT value FROM meta WHERE key = 'seq'").fetchone()["value"]


# ---------- użytkownicy ----------
def get_user_by_email(conn, email: str):
    return conn.execute("SELECT * FROM users WHERE email = ?", (email.strip(),)).fetchone()


def get_user_by_id(conn, user_id: str):
    return conn.execute("SELECT * FROM users WHERE id = ?", (user_id,)).fetchone()


def create_user(conn, user_id: str, email: str, display_name: str, password: str):
    ts = now_ms()
    conn.execute(
        """INSERT INTO users (id, email, displayName, password_hash, is_admin, isActive, createdAt, updatedAt)
           VALUES (?, ?, ?, ?, 0, 1, ?, ?)""",
        (user_id, email.strip(), display_name.strip(), hash_password(password), ts, ts),
    )
    return get_user_by_id(conn, user_id)