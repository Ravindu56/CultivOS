"""Recommendations and deleted fields"""

import sqlalchemy as sa
from alembic import op
from sqlalchemy.dialects.postgresql import JSONB

revision = "0001"
down_revision = None

SCHEMA = "recommendation"


def upgrade() -> None:
    op.create_table(
        "recommendation",
        sa.Column("id", sa.Uuid, primary_key=True),
        sa.Column("field_id", sa.Uuid, nullable=False),
        sa.Column("owner_id", sa.Uuid, nullable=False),
        sa.Column("season", sa.Text, nullable=False),
        sa.Column("season_year", sa.Integer, nullable=False),
        sa.Column("rules_version", sa.Text, nullable=False),
        sa.Column("test_data", sa.Boolean, nullable=False),
        sa.Column("inputs", JSONB, nullable=False),
        sa.Column("result", JSONB, nullable=False),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False),
        schema=SCHEMA,
    )
    op.create_index("recommendation_field_idx", "recommendation", ["field_id", "created_at"], schema=SCHEMA)
    op.create_table(
        "deleted_field",
        sa.Column("field_id", sa.Uuid, primary_key=True),
        sa.Column("deleted_at", sa.DateTime(timezone=True), nullable=False, server_default=sa.func.now()),
        schema=SCHEMA,
    )


def downgrade() -> None:
    op.drop_table("deleted_field", schema=SCHEMA)
    op.drop_table("recommendation", schema=SCHEMA)
