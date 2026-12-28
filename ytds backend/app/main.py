import logging

from fastapi import FastAPI

from app.routes.auth import router as auth_router
from book_test.routes import router as book_test_router
from exam_test.routes import router as exam_test_router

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

# Exam Test -> Practice Test (students) and its admin endpoints
app.include_router(exam_test_router)

# Book Test -> Practice Test: AI (Groq) questions from uploaded books
app.include_router(book_test_router)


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
