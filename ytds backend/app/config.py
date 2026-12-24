import os
from dotenv import load_dotenv

# Load environment variables
load_dotenv()

# Supabase configuration
SUPABASE_URL = os.getenv("SUPABASE_URL")
SUPABASE_KEY = os.getenv("SUPABASE_KEY")
SUPABASE_SERVICE_ROLE_KEY = os.getenv("SUPABASE_SERVICE_ROLE_KEY")

# Validate configuration
if not SUPABASE_URL:
    raise RuntimeError("SUPABASE_URL is missing from .env")

if not SUPABASE_KEY:
    raise RuntimeError("SUPABASE_KEY is missing from .env")

if not SUPABASE_SERVICE_ROLE_KEY:
    raise RuntimeError("SUPABASE_SERVICE_ROLE_KEY is missing from .env")


def _is_secret_key(key: str) -> bool:
    """True for a service-role / secret key (new sb_secret_ format or legacy JWT)."""
    if key.startswith("sb_secret_"):
        return True
    try:
        import base64
        import json

        payload = key.split(".")[1]
        payload += "=" * (-len(payload) % 4)
        return json.loads(base64.urlsafe_b64decode(payload)).get("role") == "service_role"
    except Exception:
        return False


# SUPABASE_KEY must be the public (anon / publishable) key. If it is the secret
# key, Row Level Security is silently bypassed for requests made "as the student".
if SUPABASE_KEY == SUPABASE_SERVICE_ROLE_KEY or _is_secret_key(SUPABASE_KEY):
    import logging

    logging.getLogger(__name__).warning(
        "SUPABASE_KEY is a SECRET/service-role key. Put the publishable (anon) key in "
        "SUPABASE_KEY (Supabase -> Project Settings -> API Keys), otherwise Row Level "
        "Security is bypassed."
    )
