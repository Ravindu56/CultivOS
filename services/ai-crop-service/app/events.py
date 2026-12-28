"""Deletes a field's recommendations when field-service says the field is gone."""

import asyncio
import logging
from uuid import UUID

from aiokafka import AIOKafkaConsumer, AIOKafkaProducer
from pydantic import BaseModel, ValidationError

from app.repository import Repository
from app.settings import Settings

log = logging.getLogger(__name__)

TOPIC = "field.deleted"
GROUP = "ai-crop-service"
RETRY_AFTER_SECONDS = 5


class FieldDeleted(BaseModel):
    fieldId: UUID


async def follow(settings: Settings, repository: Repository) -> None:
    """Runs until it is cancelled. The service works without Kafka, and events wait there."""
    while True:
        try:
            await _consume(settings, repository)
        except Exception as error:
            # The event stays unconfirmed, so it is read again.
            log.warning("Events cannot be handled now, trying again: %s", type(error).__name__)
        await asyncio.sleep(RETRY_AFTER_SECONDS)


async def _consume(settings: Settings, repository: Repository) -> None:
    producer = AIOKafkaProducer(bootstrap_servers=settings.kafka_bootstrap, acks="all")
    consumer = AIOKafkaConsumer(
        TOPIC,
        bootstrap_servers=settings.kafka_bootstrap,
        group_id=GROUP,
        auto_offset_reset="earliest",
        enable_auto_commit=False,
    )
    try:
        await producer.start()
        await consumer.start()
        async for event in consumer:
            try:
                deleted = FieldDeleted.model_validate_json(event.value or b"")
            except ValidationError:
                # Reading it again gives the same result, so set it aside at once.
                log.error("Event at %s-%d@%d cannot be read", TOPIC, event.partition, event.offset)
                headers = [("consumer-group", GROUP.encode())]
                await producer.send_and_wait(f"{TOPIC}.dlt", event.value, event.key, headers=headers)
            else:
                await repository.delete_field(deleted.fieldId)
            await consumer.commit()
    finally:
        await consumer.stop()
        await producer.stop()
