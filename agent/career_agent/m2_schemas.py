from typing import Annotated, Literal
from pydantic import BaseModel, ConfigDict, Field, StringConstraints, ValidationError, model_validator

ShortText = Annotated[str, StringConstraints(strip_whitespace=True, min_length=1, max_length=400)]
Reference = Annotated[str, StringConstraints(pattern=r'^[JR][1-9][0-9]{0,3}$')]
Kind = Literal['resume_bullets', 'cover_letter']

class Strict(BaseModel):
    model_config = ConfigDict(extra='forbid', strict=True)

class Fragment(Strict):
    id: Reference
    text: Annotated[str, StringConstraints(min_length=1, max_length=16000)]
    source: Literal['resume','responsibilities','requirements','user_responsibilities','user_requirements']

    section: Annotated[str, StringConstraints(max_length=240)] | None = None
    lineStart: int | None = Field(default=None,ge=1,le=16000)
    lineEnd: int | None = Field(default=None,ge=1,le=16000)

    def provider_fields(self):
        return self.model_dump(exclude={'lineStart','lineEnd'},exclude_none=True)

class Inputs(Strict):
    resumeFragments: list[Fragment] = Field(min_length=1,max_length=200)
    jdFragments: list[Fragment] = Field(min_length=1,max_length=200)

    @model_validator(mode='after')
    def valid_document_sides(self):
        for frags,prefix in ((self.resumeFragments,'R'),(self.jdFragments,'J')):
            if len({f.id for f in frags}) != len(frags) or any(not f.id.startswith(prefix) or (f.source == 'resume') != (prefix == 'R') for f in frags):
                raise ValueError('invalid document fragments')
        return self

class Requirement(Strict):
    jdRef: Reference
    requirement: ShortText
    importance: Literal['required','preferred','unspecified']

class RequirementList(Strict):
    requirements: list[Requirement] = Field(min_length=1,max_length=30)

class Assessment(Strict):
    index: int = Field(ge=0,lt=30)
    resumeRefs: list[Reference] = Field(max_length=5)
    status: Literal['supported','partial','not_found']
    reason: ShortText
    suggestion: ShortText

class Assessments(Strict):
    assessments: list[dict] = Field(min_length=1,max_length=30)

class GapItem(Requirement):
    resumeRefs: list[Reference]
    status: Literal['supported','partial','not_found','pending']
    reason: ShortText
    suggestion: ShortText

class Selection(Strict):
    resumeRefs: list[Reference] = Field(max_length=6)
    missingJdRefs: list[Reference] = Field(max_length=6)

class OutputRejected(ValueError):
    pass

def parse_result(schema, value):
    try:
        return schema.model_validate(value)
    except ValidationError:
        raise OutputRejected('模型结果格式不合规，未保存') from None

def verify_refs(refs, allowed):
    if len(set(refs)) != len(refs) or not set(refs) <= allowed:
        raise OutputRejected('模型引用了未知或重复的原文片段，未保存')
