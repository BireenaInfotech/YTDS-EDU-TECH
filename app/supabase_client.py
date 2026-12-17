
from supabase import create_client

from app.config import SUPABASE_URL, SUPABASE_KEY


def get_supabase():
    """
    Create a Supabase client.
    """

    supabase = create_client(
        SUPABASE_URL,
        SUPABASE_KEY
    )

    return supabase
