FROM python:3.13-slim
RUN pip install --no-cache-dir "PyJWT[crypto]==2.10.1"
COPY issuer.py /app/issuer.py
USER nobody
EXPOSE 8190
CMD ["python", "-I", "/app/issuer.py"]
