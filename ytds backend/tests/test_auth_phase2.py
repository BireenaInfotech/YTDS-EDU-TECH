import pytest
import os
from fastapi.testclient import TestClient

# Mock environment variables for testing
os.environ["SUPABASE_URL"] = "https://mock.supabase.co"
os.environ["SUPABASE_KEY"] = "mock_key"
os.environ["SUPABASE_SERVICE_ROLE_KEY"] = "mock_service_role_key"

from app.main import app

client = TestClient(app)

def test_home_route():
    response = client.get("/")
    assert response.status_code == 200
    assert response.json()["success"] is True

def test_password_mismatch():
    response = client.post("/auth/register", json={
        "full_name": "Aarav Sharma",
        "mobile_number": "9876543210",
        "email": "aarav@example.com",
        "district": "Bengaluru",
        "state": "Karnataka",
        "password": "Password123",
        "confirm_password": "WrongPassword"
    })
    assert response.status_code == 422

def test_missing_auth_header():
    response = client.get("/auth/profile")
    assert response.status_code == 401  # Missing Authorization header
