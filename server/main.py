"""Expense Tracker – serwer lokalny (FastAPI).

Uruchomienie:  uvicorn main:app --host 0.0.0.0 --port 8000
Dokumentacja:  http://localhost:8000/docs  (przycisk "Authorize" -> wklej token z /auth/login)

Konto testowe: admin@local / admin123
"""
import io
import os
import re
import sqlite3
import uuid
from contextlib import asynccontextmanager
from datetime import date, datetime, timedelta
from pathlib import Path
from typing import Optional

from fastapi import Depends, FastAPI, File, HTTPException, Query, UploadFile
from PIL import Image
from pydantic import BaseModel, Field

import ai
import sync
from auth import create_access_token, get_current_user, get_db, user_public
from database import create_user, get_user_by_email, init_db, now_ms
from passwords import DUMMY_HASH, verify_password

UPLOAD_DIR = Path(__file__).parent / "uploads"
UPLOAD_DIR.mkdir(exist_ok=True)
MAX_UPLOAD_BYTES = 10 * 1024 * 1024  # 10 MB
AI_DAILY_LIMIT = int(os.getenv("AI_DAILY_LIMIT", "30"))  # paragonów dziennie na użytkownika (admin bez limitu)
EMAIL_RE = re.compile(r"^[^@\s]+@[^@\s]+$")


@asynccontextmanager
async def lifespan(app: FastAPI):
    init_db()  # tworzy tabele i konto admin@local
    yield


app = FastAPI(title="Expense Tracker API", lifespan=lifespan)

CurrentUser = Depends(get_current_user)
Db = Depends(get_db)


# ======================================================================
# Pomocnicze: daty jako milisekundy (jak w aplikacji), czas lokalny laptopa
# ======================================================================
def to_ms(d: datetime) -> int:
    return int(d.timestamp() * 1000)


def month_range_ms(month: str) -> tuple[int, int]:
    """'2026-12' -> (początek grudnia, początek stycznia) w ms; koniec bez włączenia."""
    try:
        y, m = map(int, month.split("-"))
        start = datetime(y, m, 1)
    except ValueError:
        raise HTTPException(400, "month musi mieć format YYYY-MM")
    end = datetime(y + (m == 12), m % 12 + 1, 1)
    return to_ms(start), to_ms(end)


def current_month() -> str:
    return date.today().strftime("%Y-%m")


def prev_month(month: str) -> str:
    y, m = map(int, month.split("-"))
    return f"{y - 1}-12" if m == 1 else f"{y}-{m - 1:02d}"


def resolve_range(month: Optional[str], date_from: Optional[date], date_to: Optional[date]) -> tuple[int, int]:
    """Podaj ALBO date_from+date_to (włącznie), ALBO month (domyślnie bieżący)."""
    if (date_from is None) != (date_to is None):
        raise HTTPException(400, "Podaj jednocześnie date_from i date_to")
    if date_from and date_to:
        if date_from > date_to:
            raise HTTPException(400, "date_from nie może być późniejsze niż date_to")
        start = datetime.combine(date_from, datetime.min.time())
        end = datetime.combine(date_to + timedelta(days=1), datetime.min.time())
        return to_ms(start), to_ms(end)
    return month_range_ms(month or current_month())


def zl(grosze: int | None) -> float | None:
    return None if grosze is None else round(grosze / 100, 2)


def total_between(conn, owner: str, start: int, end: int) -> int:
    row = conn.execute(
        """SELECT COALESCE(SUM(amount), 0) AS t FROM expenses
           WHERE owner_id = ? AND deletedAt IS NULL AND date >= ? AND date < ?""",
        (owner, start, end),
    ).fetchone()
    return row["t"]


# ======================================================================
# Logowanie
# ======================================================================
class RegisterIn(BaseModel):
    email: str = Field(max_length=200)
    password: str = Field(min_length=6, max_length=200)
    displayName: str = Field("", max_length=100)


class LoginIn(BaseModel):
    email: str = Field(max_length=200)
    password: str = Field(max_length=200)


def token_response(user) -> dict:
    return {"access_token": create_access_token(user["id"]), "token_type": "bearer",
            "user": user_public(user)}


@app.get("/")
def health():
    return {"status": "ok", "time": now_ms()}


@app.post("/auth/register", status_code=201)
def register(body: RegisterIn, conn: sqlite3.Connection = Db):
    email = body.email.strip()
    if not EMAIL_RE.match(email):
        raise HTTPException(400, "Niepoprawny adres e-mail")
    if get_user_by_email(conn, email):
        raise HTTPException(409, "Konto z tym adresem już istnieje")
    user = create_user(conn, str(uuid.uuid4()), email,
                       body.displayName.strip() or email.split("@")[0], body.password)
    conn.commit()
    return token_response(user)


@app.post("/auth/login")
def login(body: LoginIn, conn: sqlite3.Connection = Db):
    user = get_user_by_email(conn, body.email)
    # Hash liczymy zawsze – czas odpowiedzi nie zdradza, czy e-mail istnieje
    ok = verify_password(body.password, user["password_hash"] if user else DUMMY_HASH)
    if not user or not ok:
        raise HTTPException(401, "Nieprawidłowy e-mail lub hasło")
    if not user["isActive"]:
        raise HTTPException(403, "Konto jest nieaktywne")
    return token_response(user)


@app.get("/auth/me")
def me(user=CurrentUser):
    return user_public(user)


# ======================================================================
# Synchronizacja z aplikacją
# ======================================================================
@app.post("/sync/push")
def sync_push(payload: dict, user=CurrentUser, conn: sqlite3.Connection = Db):
    """Zmienione wiersze z telefonu: {"categories": [...], "products": [...], "expenses": [...],
    "budgets": [...], "recurring_payments": [...]} – pola jak w encjach Room."""
    try:
        return sync.push(conn, user["id"], payload)
    except sync.SyncError as e:
        raise HTTPException(400, str(e))


@app.get("/sync/pull")
def sync_pull(since: int = Query(0, ge=0), user=CurrentUser, conn: sqlite3.Connection = Db):
    """Wszystko, co zmieniło się po kursorze `since`, oraz nowy kursor."""
    return sync.pull(conn, user["id"], since)


# ======================================================================
# AI: poprawianie odczytanego paragonu (tylko dla zalogowanych)
# ======================================================================
class ParsedItemIn(BaseModel):
    name: str = Field(max_length=200)
    quantity: float = 1
    total_price: float = 0


class ReceiptEnhanceIn(BaseModel):
    lines: list[str] = Field(min_length=1, max_length=400)
    items: list[ParsedItemIn] = Field(default_factory=list, max_length=300)
    categories: list[str] = Field(default_factory=list, max_length=200)


@app.post("/receipts/enhance")
def enhance_receipt(body: ReceiptEnhanceIn, user=CurrentUser, conn: sqlite3.Connection = Db):
    today = date.today().isoformat()
    used = conn.execute("SELECT count FROM ai_usage WHERE owner_id = ? AND day = ?",
                        (user["id"], today)).fetchone()
    used = used["count"] if used else 0
    if not user["is_admin"] and used >= AI_DAILY_LIMIT:
        raise HTTPException(429, f"Dzienny limit AI ({AI_DAILY_LIMIT} paragonów) został wykorzystany")

    lines = [line[:200] for line in body.lines]
    try:
        result = ai.enhance_receipt(lines, [i.model_dump() for i in body.items], body.categories)
    except ai.AiUnavailable as e:
        raise HTTPException(503, str(e))
    except ai.AiRateLimited as e:
        raise HTTPException(429, str(e))  # limit dostawcy (np. darmowy Gemini) – nie liczymy użycia
    except ai.AiError as e:
        raise HTTPException(502, str(e))

    conn.execute(
        """INSERT INTO ai_usage (owner_id, day, count) VALUES (?, ?, 1)
           ON CONFLICT(owner_id, day) DO UPDATE SET count = count + 1""",
        (user["id"], today),
    )
    conn.commit()
    return {**result, "used_today": used + 1,
            "daily_limit": None if user["is_admin"] else AI_DAILY_LIMIT}


# ======================================================================
# Zdjęcia paragonów
# ======================================================================
def image_extension(data: bytes) -> str | None:
    """Sprawdza, czy bajty to obraz, i zwraca rozszerzenie wg rzeczywistego formatu."""
    try:
        img = Image.open(io.BytesIO(data))
        fmt = (img.format or "").lower()
        img.verify()
    except Exception:
        return None
    return {"jpeg": ".jpg", "png": ".png", "webp": ".webp", "heic": ".heic"}.get(fmt, ".img")


@app.post("/receipts", status_code=201)
def upload_receipt(file: UploadFile = File(...), user=CurrentUser, conn: sqlite3.Connection = Db):
    data = file.file.read(MAX_UPLOAD_BYTES + 1)
    if len(data) > MAX_UPLOAD_BYTES:
        raise HTTPException(413, "Plik jest za duży (max 10 MB)")
    ext = image_extension(data)
    if ext is None:
        raise HTTPException(400, "Plik nie jest poprawnym obrazem")

    filename = f"{uuid.uuid4().hex}{ext}"  # nazwa losowa, rozszerzenie z formatu obrazu
    (UPLOAD_DIR / filename).write_bytes(data)
    cur = conn.execute("INSERT INTO receipts (owner_id, image_path, created_at) VALUES (?, ?, ?)",
                       (user["id"], filename, now_ms()))
    conn.commit()
    return {"id": cur.lastrowid, "image_path": filename}


@app.get("/receipts")
def list_receipts(user=CurrentUser, conn: sqlite3.Connection = Db):
    rows = conn.execute("SELECT id, image_path, created_at FROM receipts WHERE owner_id = ? ORDER BY id DESC",
                        (user["id"],)).fetchall()
    return [dict(r) for r in rows]


# ======================================================================
# Odczyt danych (np. do podglądu w /docs). Zapis odbywa się przez synchronizację.
# ======================================================================
EXPENSE_SELECT = """
    SELECT e.id, e.product_id, p.name AS product, e.quantity,
           e.amount, e.date, p.category_id, c.name AS category
    FROM expenses e
    JOIN products   p ON p.owner_id = e.owner_id AND p.id = e.product_id
    JOIN categories c ON c.owner_id = p.owner_id AND c.id = p.category_id
    WHERE e.owner_id = ? AND e.deletedAt IS NULL
"""


def expense_out(row) -> dict:
    item = dict(row)
    item["amount_zl"] = zl(item["amount"])
    item["date_iso"] = datetime.fromtimestamp(item["date"] / 1000).isoformat(timespec="seconds")
    return item


@app.get("/categories")
def list_categories(user=CurrentUser, conn: sqlite3.Connection = Db):
    rows = conn.execute(
        """SELECT id, name, iconName, is_builtin FROM categories
           WHERE owner_id = ? AND deletedAt IS NULL ORDER BY name""", (user["id"],)).fetchall()
    return [{**dict(r), "is_builtin": bool(r["is_builtin"])} for r in rows]


@app.get("/expenses")
def get_expenses(
    date_from: Optional[date] = None,
    date_to: Optional[date] = None,
    category_id: Optional[str] = None,
    limit: int = Query(100, ge=1, le=1000),
    user=CurrentUser,
    conn: sqlite3.Connection = Db,
):
    """Wydatki po zakresie dat i/lub kategorii (najnowsze pierwsze)."""
    sql, params = EXPENSE_SELECT, [user["id"]]
    if date_from:
        sql += " AND e.date >= ?"
        params.append(to_ms(datetime.combine(date_from, datetime.min.time())))
    if date_to:
        sql += " AND e.date < ?"
        params.append(to_ms(datetime.combine(date_to + timedelta(days=1), datetime.min.time())))
    if category_id:
        sql += " AND p.category_id = ?"
        params.append(category_id)
    sql += " ORDER BY e.date DESC LIMIT ?"
    params.append(limit)
    return [expense_out(r) for r in conn.execute(sql, params).fetchall()]


@app.get("/summary/categories")
def summary_by_category(
    month: Optional[str] = None,
    date_from: Optional[date] = None,
    date_to: Optional[date] = None,
    user=CurrentUser,
    conn: sqlite3.Connection = Db,
):
    """Suma w każdej kategorii (dane do wykresu kołowego i 'top 3')."""
    start, end = resolve_range(month, date_from, date_to)
    rows = conn.execute(
        """SELECT c.id AS category_id, c.name AS category, c.iconName, SUM(e.amount) AS total
           FROM expenses e
           JOIN products   p ON p.owner_id = e.owner_id AND p.id = e.product_id
           JOIN categories c ON c.owner_id = p.owner_id AND c.id = p.category_id
           WHERE e.owner_id = ? AND e.deletedAt IS NULL AND e.date >= ? AND e.date < ?
           GROUP BY c.id ORDER BY total DESC""",
        (user["id"], start, end),
    ).fetchall()
    items = [dict(r) for r in rows]
    total = sum(i["total"] for i in items)
    for i in items:
        i["percent"] = round(i["total"] / total * 100, 1) if total else 0
        i["total_zl"] = zl(i["total"])
    return {"total": total, "total_zl": zl(total), "categories": items, "top3": items[:3]}


@app.get("/summary/compare")
def compare_months(month: Optional[str] = None, user=CurrentUser, conn: sqlite3.Connection = Db):
    """Suma wydatków w danym i poprzednim miesiącu."""
    month = month or current_month()
    cur_total = total_between(conn, user["id"], *month_range_ms(month))
    pm = prev_month(month)
    prev_total = total_between(conn, user["id"], *month_range_ms(pm))
    diff = cur_total - prev_total
    return {"month": month, "total_zl": zl(cur_total), "previous_month": pm,
            "previous_total_zl": zl(prev_total), "difference_zl": zl(diff),
            "difference_percent": round(diff / prev_total * 100, 1) if prev_total else None}


@app.get("/budget")
def get_budget(month: Optional[str] = None, user=CurrentUser, conn: sqlite3.Connection = Db):
    """Budżet miesiąca: limit, wydano, pozostało (w zł)."""
    month = month or current_month()
    spent = total_between(conn, user["id"], *month_range_ms(month))
    row = conn.execute("SELECT amount FROM budgets WHERE owner_id = ? AND month = ? AND deletedAt IS NULL",
                       (user["id"], month)).fetchone()
    limit = row["amount"] if row else None
    return {"month": month, "budget_zl": zl(limit), "spent_zl": zl(spent),
            "remaining_zl": zl(limit - spent) if limit is not None else None}