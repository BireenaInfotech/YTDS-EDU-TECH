import logging
from contextlib import asynccontextmanager

from fastapi import FastAPI

from app import admin_sync
from app.routes.auth import router as auth_router
from book_test.routes import router as book_test_router
from downloads.routes import router as downloads_router
from exam_test.routes import router as exam_test_router
from notifications.routes import router as notifications_router
from support.routes import router as support_router

logging.basicConfig(level=logging.INFO)


@asynccontextmanager
async def lifespan(_app: FastAPI):
    sync = admin_sync.from_env()
    if sync:
        sync.start()
    yield
    if sync:
        sync.stop()


app = FastAPI(
    title="Education App API",
    description="Backend API for the Education App",
    version="1.0.0",
    lifespan=lifespan,
)

# Register authentication routes
app.include_router(
    auth_router,
    prefix="/auth",
    tags=["Authentication"]
)

# Exam Test -> Practice Test (students) and its admin endpoints
app.include_router(exam_test_router)

# Book Test -> Practice Test: AI (Groq) questions from uploaded books
app.include_router(book_test_router)

# Study files students can save on their phone, and My Downloads
app.include_router(downloads_router)

# Help & Support messages, and the Notifications list
app.include_router(support_router)
app.include_router(notifications_router)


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
