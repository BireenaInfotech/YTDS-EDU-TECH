import pytest
import os

# Set dummy env vars before importing app
os.environ["SUPABASE_URL"] = "https://mock.supabase.co"
os.environ["SUPABASE_KEY"] = "mock_key"
os.environ["SUPABASE_SERVICE_ROLE_KEY"] = "mock_service_role_key"

from fastapi.testclient import TestClient
from app.main import app

client = TestClient(app)

def test_home_route():
    response = client.get("/")
    assert response.status_code == 200
    assert response.json()["success"] is True

def test_password_mismatch():
    response = client.post("/auth/register", json={
        "full_name": "Test Student",
        "mobile_number": "9876543210",
        "email": "test@example.com",
        "district": "Test District",
        "state": "Test State",
        "password": "Password123",
        "confirm_password": "DifferentPassword"
    })
    assert response.status_code == 422 # Validation error
