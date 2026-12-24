import pytest
import os
from unittest.mock import patch, MagicMock

# Mock environment variables for testing
os.environ["SUPABASE_URL"] = "https://mock.supabase.co"
os.environ["SUPABASE_KEY"] = "mock_key"
os.environ["SUPABASE_SERVICE_ROLE_KEY"] = "mock_service_role_key"

from fastapi.testclient import TestClient
from app.main import app

client = TestClient(app)

@patch("app.routes.auth.get_admin_supabase")
@patch("app.routes.auth.get_supabase")
def test_resend_otp_no_pending(mock_get_supabase, mock_get_admin):
    mock_admin = MagicMock()
    # No pending registration, but the student has a profile (login resend)
    mock_admin.table().select().eq().execute.return_value = MagicMock(
        data=[{"email": "test@example.com"}]
    )
    mock_get_admin.return_value = mock_admin

    mock_sup = MagicMock()
    mock_get_supabase.return_value = mock_sup

    response = client.post("/auth/resend-otp", json={"email": "test@example.com"})
    assert response.status_code == 200
    assert response.json()["success"] is True

def test_resend_otp_invalid_email():
    response = client.post("/auth/resend-otp", json={"email": "not-an-email"})
    assert response.status_code == 422

