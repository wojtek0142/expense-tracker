"""Synchronizacja z aplikacją (push / pull).

PUSH – aplikacja wysyła zmienione wiersze. Zasada "ostatni zapis wygrywa":
       wiersz z telefonu nadpisuje serwer, jeśli jego updatedAt jest >= updatedAt na serwerze.
PULL – aplikacja podaje kursor `since` (numer ostatniej znanej zmiany) i dostaje wszystko,
       co zmieniło się później, oraz nowy kursor.

Usunięcia przechodzą jako zwykła zmiana (deletedAt != null), dlatego nic nie jest kasowane fizycznie.
Każdy użytkownik widzi i zmienia wyłącznie swoje wiersze (owner_id).
"""
import sqlite3

from database import SYNC_TABLES, current_seq, next_seq

MAX_ROWS_PER_PUSH = 5000

# Typ każdej kolumny: s = tekst, i = liczba całkowita, f = liczba, b = prawda/fałsz; "?" = może być null
COLUMN_TYPES = {
    "id": "s", "name": "s", "iconName": "s", "user_id": "s?", "name_key": "s",
    "category_id": "s", "product_id": "s", "month": "s", "frequency": "s",
    "is_builtin": "b", "quantity": "f",
    "amount": "i", "date": "i", "createdAt": "i", "updatedAt": "i", "deletedAt": "i?",
    "start_date": "i", "next_due_date": "i", "last_paid_date": "i?",
}

# Domyślne wartości dla pól, których starsza wersja aplikacji mogła nie wysłać
DEFAULTS = {"iconName": "category", "is_builtin": False, "user_id": None,
            "deletedAt": None, "last_paid_date": None}


class SyncError(ValueError):
    pass


def _coerce(column: str, value):
    kind = COLUMN_TYPES[column]
    nullable = kind.endswith("?")
    kind = kind.rstrip("?")
    if value is None:
        if nullable:
            return None
        raise SyncError(f"pole {column} nie może być puste")
    if kind == "s":
        if not isinstance(value, str) or len(value) > 500:
            raise SyncError(f"pole {column} musi być tekstem")
        return value
    if kind == "b":
        if isinstance(value, bool):
            return int(value)
        if value in (0, 1):
            return int(value)
        raise SyncError(f"pole {column} musi być true/false")
    if kind == "i":
        if isinstance(value, bool) or not isinstance(value, (int, float)) or value != int(value):
            raise SyncError(f"pole {column} musi być liczbą całkowitą")
        return int(value)
    if kind == "f":
        if isinstance(value, bool) or not isinstance(value, (int, float)):
            raise SyncError(f"pole {column} musi być liczbą")
        return float(value)
    raise SyncError(f"nieznany typ pola {column}")


def normalize_row(table: str, row: dict, owner_id: str) -> dict:
    """Sprawdza typy i zwraca wiersz gotowy do zapisu. Rzuca SyncError przy złych danych."""
    if not isinstance(row, dict):
        raise SyncError("wiersz musi być obiektem")
    spec = SYNC_TABLES[table]
    out = {}
    for column in spec["columns"]:
        value = row.get(column, DEFAULTS.get(column))
        if column not in row and column not in DEFAULTS:
            raise SyncError(f"brak pola {column}")
        out[column] = _coerce(column, value)

    # Bezpieczeństwo: wiersz zawsze należy do zalogowanego użytkownika.
    # Wyjątek: kategorie wbudowane mają user_id = null (tak jak w aplikacji).
    if "user_id" in out and not (table == "categories" and out["user_id"] is None):
        out["user_id"] = owner_id
    return out


def push(conn: sqlite3.Connection, owner_id: str, payload: dict) -> dict:
    """Zapisuje zmiany z telefonu. Zwraca liczniki i ewentualne błędy poszczególnych wierszy."""
    if not isinstance(payload, dict):
        raise SyncError("niepoprawne dane")
    total = sum(len(payload.get(t) or []) for t in SYNC_TABLES)
    if total > MAX_ROWS_PER_PUSH:
        raise SyncError(f"za dużo wierszy naraz (max {MAX_ROWS_PER_PUSH})")

    accepted, skipped, errors = {}, {}, []
    for table, spec in SYNC_TABLES.items():
        rows = payload.get(table) or []
        if not isinstance(rows, list):
            raise SyncError(f"{table} musi być listą")
        accepted[table] = skipped[table] = 0
        key_cols = spec["key"]

        for raw in rows:
            try:
                row = normalize_row(table, raw, owner_id)
            except SyncError as e:
                errors.append({"table": table, "id": (raw or {}).get(key_cols[0]) if isinstance(raw, dict) else None,
                               "error": str(e)})
                continue

            where = " AND ".join(f"{k} = ?" for k in key_cols)
            existing = conn.execute(
                f"SELECT updatedAt FROM {table} WHERE owner_id = ? AND {where}",
                (owner_id, *[row[k] for k in key_cols]),
            ).fetchone()

            # Ostatni zapis wygrywa; starsza wersja z telefonu nie nadpisze nowszej z serwera
            if existing is not None and row["updatedAt"] < existing["updatedAt"]:
                skipped[table] += 1
                continue

            columns = ["owner_id", *spec["columns"], "server_modified_at"]
            values = [owner_id, *[row[c] for c in spec["columns"]], next_seq(conn)]
            updates = ", ".join(f"{c} = excluded.{c}" for c in columns if c not in ("owner_id", *key_cols))
            conn.execute(
                f"""INSERT INTO {table} ({", ".join(columns)})
                    VALUES ({", ".join("?" for _ in columns)})
                    ON CONFLICT(owner_id, {", ".join(key_cols)}) DO UPDATE SET {updates}""",
                values,
            )
            accepted[table] += 1

    conn.commit()
    return {"accepted": accepted, "skipped": skipped, "errors": errors, "cursor": current_seq(conn)}


def pull(conn: sqlite3.Connection, owner_id: str, since: int) -> dict:
    """Zwraca wiersze zmienione po kursorze `since` oraz nowy kursor."""
    # Odczyt w jednej transakcji = spójny obraz bazy (kursor pasuje do zwróconych danych)
    conn.execute("BEGIN")
    try:
        cursor = current_seq(conn)
        tables = {}
        for table, spec in SYNC_TABLES.items():
            rows = conn.execute(
                f"""SELECT {", ".join(spec["columns"])} FROM {table}
                    WHERE owner_id = ? AND server_modified_at > ? AND server_modified_at <= ?
                    ORDER BY server_modified_at""",
                (owner_id, since, cursor),
            ).fetchall()
            out = []
            for r in rows:
                item = dict(r)
                for b in spec["booleans"]:
                    item[b] = bool(item[b])
                out.append(item)
            tables[table] = out
    finally:
        conn.execute("COMMIT")
    return {"cursor": cursor, **tables}