FROM python:3.13-slim

ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1 \
    PIP_NO_CACHE_DIR=1 \
    PLAYWRIGHT_BROWSERS_PATH=/ms-playwright

WORKDIR /app

# The Playwright driver is a Node binary that needs libatomic before
# `playwright install` can run its own dependency step on slim images.
RUN apt-get update \
    && apt-get install -y --no-install-recommends libatomic1 \
    && rm -rf /var/lib/apt/lists/*

COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt \
    && python -m playwright install --with-deps chromium \
    && chmod -R a+rX /ms-playwright

COPY connector_runner ./connector_runner

RUN useradd --create-home --uid 10001 runner && chown -R runner:runner /app
USER runner

EXPOSE 8000
CMD ["uvicorn", "connector_runner.app:app", "--host", "0.0.0.0", "--port", "8000"]
