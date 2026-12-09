"""Logowanie: tokeny JWT i zależność FastAPI, która wpuszcza tylko zalogowanych.

Aplikacja wysyła token w nagłówku:  Authorization: Bearer <token>
"""
import os
import secrets
import sqlite3
from datetime import datetime, timedelta, timezone
from pathlib import Path

import jwt
from fastapi import Depends, HTTPException, status
from fastapi.security import HTTPAuthorizationCredentials, HTTPBearer

from database import get_conn, get_user_by_id

ALGORITHM = "HS256"
# Serwer działa lokalnie na potrzeby prezentacji – token ważny 7 dni, żeby nie logować się co chwilę
TOKEN_LIFETIME = timedelta(days=7)

_SECRET_FILE = Path(__file__).parent / ".jwt_secret"


def _load_secret() -> str:
    """Klucz podpisujący tokeny: ze zmiennej JWT_SECRET albo z pliku .jwt_secret (tworzony raz).
    Dzięki zapisowi w pliku tokeny są ważne także po restarcie serwera."""
    env = os.getenv("JWT_SECRET")
    if env:
        return env
    if _SECRET_FILE.exists():
        return _SECRET_FILE.read_text().strip()
    secret = secrets.token_hex(32)
    _SECRET_FILE.write_text(secret)
    return secret


SECRET_KEY = _load_secret()
_bearer = HTTPBearer(auto_error=False)


def get_db():
    """Połączenie z bazą na czas jednego żądania, zawsze zamykane."""
    conn = get_conn()
    try:
        yield conn
    finally:
        conn.close()


def create_access_token(user_id: str) -> str:
    now = datetime.now(timezone.utc)
    payload = {"sub": user_id, "iat": now, "exp": now + TOKEN_LIFETIME}
    return jwt.encode(payload, SECRET_KEY, algorithm=ALGORITHM)


def _unauthorized(detail: str) -> HTTPException:
    return HTTPException(
        status_code=status.HTTP_401_UNAUTHORIZED,
        detail=detail,
        headers={"WWW-Authenticate": "Bearer"},
    )


def get_current_user(
    credentials: HTTPAuthorizationCredentials | None = Depends(_bearer),
    conn: sqlite3.Connection = Depends(get_db),
) -> sqlite3.Row:
    """Zależność dla chronionych endpointów. Bez ważnego tokenu -> 401."""
    if credentials is None or credentials.scheme.lower() != "bearer":
        raise _unauthorized("Wymagane logowanie")
    try:
        payload = jwt.decode(credentials.credentials, SECRET_KEY, algorithms=[ALGORITHM])
    except jwt.ExpiredSignatureError:
        raise _unauthorized("Sesja wygasła – zaloguj się ponownie")
    except jwt.InvalidTokenError:
        raise _unauthorized("Nieprawidłowy token")

    user = get_user_by_id(conn, payload.get("sub", ""))
    if user is None or not user["isActive"]:
        raise _unauthorized("Konto nie istnieje lub jest nieaktywne")
    return user


def user_public(user: sqlite3.Row) -> dict:
    """Dane użytkownika bez hasha hasła."""
    return {
        "id": user["id"],
        "email": user["email"],
        "displayName": user["displayName"],
        "is_admin": bool(user["is_admin"]),
    }