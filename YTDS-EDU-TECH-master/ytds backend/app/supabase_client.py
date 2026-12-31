from supabase import create_client

from app.config import SUPABASE_URL, SUPABASE_KEY, SUPABASE_SERVICE_ROLE_KEY


def get_supabase():
    """
    Create a standard Supabase client.
    """
    return create_client(SUPABASE_URL, SUPABASE_KEY)


def get_admin_supabase():
    """
    Create a Supabase client with service role key (bypasses RLS).
    """
    return create_client(SUPABASE_URL, SUPABASE_SERVICE_ROLE_KEY)
