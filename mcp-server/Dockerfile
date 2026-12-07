FROM python:3.12-slim
WORKDIR /srv
COPY pyproject.toml .
COPY src ./src
RUN pip install --no-cache-dir .
ENV PORT=8000
EXPOSE 8000
CMD ["mesh-cdz-mcp"]
