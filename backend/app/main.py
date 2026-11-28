import logging
from io import BytesIO

from fastapi import (
    FastAPI,
    File,
    Form,
    HTTPException,
    UploadFile,
)
from google.genai import errors
from PIL import Image, ImageOps
from pydantic import BaseModel, Field

from app.models.schemas import ExtractionResponse
from app.services.gemini_service import (
    extract_nameplate,
    extract_damage,
    extract_note,
    MODEL,
)

logging.basicConfig(level=logging.INFO)
logger = logging.getLogger("fieldcapture")

app = FastAPI(
    title="FieldCapture API",
    description="AI-powered field inspection backend",
    version="1.0.0",
)

MAX_IMAGE_SIZE = 10 * 1024 * 1024
MAX_IMAGE_PIXELS = 20_000_000

ALLOWED_IMAGE_TYPES = {
    "image/jpeg",
    "image/png",
    "image/webp",
}


class NoteRequest(BaseModel):
    note: str = Field(min_length=1, max_length=5000)


def prepare_image(file: UploadFile) -> bytes:

    if file.content_type not in ALLOWED_IMAGE_TYPES:
        raise HTTPException(
            status_code=415,
            detail="Unsupported image format",
        )

    image_bytes = file.file.read(MAX_IMAGE_SIZE + 1)

    if not image_bytes:
        raise HTTPException(
            status_code=400,
            detail="Empty image file",
        )

    if len(image_bytes) > MAX_IMAGE_SIZE:
        raise HTTPException(
            status_code=413,
            detail="Image exceeds 10 MB limit",
        )

    try:
        with Image.open(BytesIO(image_bytes)) as image:

            if image.width * image.height > MAX_IMAGE_PIXELS:
                raise HTTPException(
                    status_code=413,
                    detail="Image resolution is too large",
                )

            image = ImageOps.exif_transpose(image)
            image = image.convert("RGB")

            image.thumbnail((2048, 2048))

            output = BytesIO()

            image.save(
                output,
                format="JPEG",
                quality=95,
            )

            return output.getvalue()

    except HTTPException:
        raise

    except Exception:
        raise HTTPException(
            status_code=400,
            detail="Invalid or corrupted image",
        )


def handle_extraction_error(error: Exception):

    logger.error(
        "Extraction failed: %s",
        type(error).__name__,
    )

    if isinstance(error, errors.APIError):

        if error.code == 429:
            raise HTTPException(
                status_code=429,
                detail="AI service rate limit exceeded",
            )

        if error.code in (500, 502, 503, 504):
            raise HTTPException(
                status_code=503,
                detail="AI service temporarily unavailable",
            )

    raise HTTPException(
        status_code=502,
        detail="AI extraction failed",
    )


@app.get("/")
def root():
    return {
        "application": "FieldCapture",
        "version": "1.0.0",
        "documentation": "/docs",
    }


@app.get("/health")
def health():
    return {
        "status": "healthy",
        "service": "FieldCapture API",
        "model": MODEL,
    }


@app.post(
    "/api/extract/nameplate",
    response_model=ExtractionResponse,
)
def nameplate_endpoint(
    file: UploadFile = File(...),
):

    image_bytes = prepare_image(file)

    try:
        return extract_nameplate(
            image_bytes=image_bytes,
            mime_type="image/jpeg",
        )

    except Exception as error:
        handle_extraction_error(error)


@app.post(
    "/api/extract/damage",
    response_model=ExtractionResponse,
)
def damage_endpoint(
    file: UploadFile = File(...),
    room: str = Form(...),
    surface: str = Form(...),
):

    room = room.strip()
    surface = surface.strip()

    if not room or not surface:
        raise HTTPException(
            status_code=400,
            detail="Room and surface are required",
        )

    if len(room) > 100 or len(surface) > 100:
        raise HTTPException(
            status_code=400,
            detail="Room or surface is too long",
        )

    image_bytes = prepare_image(file)

    try:
        return extract_damage(
            image_bytes=image_bytes,
            room=room,
            surface=surface,
            mime_type="image/jpeg",
        )

    except Exception as error:
        handle_extraction_error(error)


@app.post(
    "/api/extract/note",
    response_model=ExtractionResponse,
)
def note_endpoint(request: NoteRequest):

    note = request.note.strip()

    if not note:
        raise HTTPException(
            status_code=400,
            detail="Inspection note cannot be empty",
        )

    try:
        return extract_note(note)

    except Exception as error:
        handle_extraction_error(error)