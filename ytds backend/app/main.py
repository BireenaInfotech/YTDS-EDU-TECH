import logging

from fastapi import FastAPI

from app.routes.auth import router as auth_router

logging.basicConfig(level=logging.INFO)

app = FastAPI(
    title="Education App API",
    description="Backend API for the Education App",
    version="1.0.0"
)

# Register authentication routes
app.include_router(
    auth_router,
    prefix="/auth",
    tags=["Authentication"]
)


@app.get("/")
def home():
    return {
        "success": True,
        "message": "Education App API is running"
    }


@app.get("/health")
def health_check():
    return {
        "status": "healthy"
    }
