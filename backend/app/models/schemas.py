from typing import Literal

from pydantic import BaseModel, Field


class ExtractedField(BaseModel):
    value: str | None = None
    confidence: float = Field(ge=0.0, le=1.0)
    evidence: str | None = None


class NameplateExtraction(BaseModel):
    manufacturer: ExtractedField
    model_number: ExtractedField
    serial_number: ExtractedField
    manufacture_date: ExtractedField


class DamageExtraction(BaseModel):
    room: ExtractedField
    surface: ExtractedField
    damage_type: ExtractedField
    approximate_size: ExtractedField
    description: ExtractedField


class NoteExtraction(BaseModel):
    original_note: str
    room: ExtractedField
    surface: ExtractedField
    observation: ExtractedField
    recommended_action: ExtractedField


class ExtractionResponse(BaseModel):
    success: bool
    capture_type: Literal["nameplate", "damage", "note"]

    nameplate: NameplateExtraction | None = None
    damage: DamageExtraction | None = None
    note: NoteExtraction | None = None

    warnings: list[str] = Field(default_factory=list)

    model: str
    latency_ms: float = Field(ge=0.0)