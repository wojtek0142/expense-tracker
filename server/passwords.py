"""Haszowanie haseł – scrypt z biblioteki standardowej Pythona (bez dodatkowych zależności).

scrypt to funkcja celowo kosztowna obliczeniowo i pamięciowo, więc łamanie haseł
"na siłę" jest wolne. Każde hasło ma własną losową sól. Format zapisu:
    scrypt$<n>$<r>$<p>$<sól base64>$<hash base64>
"""
import base64
import hashlib
import hmac
import secrets

_N, _R, _P, _DKLEN = 2 ** 14, 8, 1, 32


def hash_password(password: str) -> str:
    salt = secrets.token_bytes(16)
    digest = hashlib.scrypt(password.encode(), salt=salt, n=_N, r=_R, p=_P, dklen=_DKLEN)
    return "$".join([
        "scrypt", str(_N), str(_R), str(_P),
        base64.b64encode(salt).decode(), base64.b64encode(digest).decode(),
    ])


def verify_password(password: str, stored: str) -> bool:
    try:
        scheme, n, r, p, salt_b64, hash_b64 = stored.split("$")
        if scheme != "scrypt":
            return False
        expected = base64.b64decode(hash_b64)
        digest = hashlib.scrypt(
            password.encode(), salt=base64.b64decode(salt_b64),
            n=int(n), r=int(r), p=int(p), dklen=len(expected),
        )
        return hmac.compare_digest(digest, expected)  # porównanie w stałym czasie
    except (ValueError, TypeError):
        return False


# Hash "na niby" – liczony, gdy użytkownik nie istnieje, żeby czas odpowiedzi
# nie zdradzał, czy dany e-mail ma konto
DUMMY_HASH = hash_password("dummy-password")