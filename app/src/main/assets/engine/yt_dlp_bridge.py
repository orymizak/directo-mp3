"""
yt_dlp_bridge.py — Puente entre Java/JNI y yt-dlp.
Se ejecuta embebido en CPython 3.11 cargado por NativePythonBridge.

Funciones:
  extract_audio(url) → dict con 'url', 'format', 'abr'
  search_tracks(query, max_results=20) → dict con 'entries'
"""

import json
import sys
import os


def _get_yt_dlp():
    """Importa yt_dlp desde el directorio de wheels instalados."""
    try:
        import yt_dlp
        return yt_dlp
    except ImportError:
        # Try adding wheels directory to path
        wheels_dir = os.environ.get("YTDLP_WHEELS_DIR", "")
        if wheels_dir and os.path.isdir(wheels_dir):
            for f in os.listdir(wheels_dir):
                if f.endswith(".whl") or f.endswith(".zip"):
                    path = os.path.join(wheels_dir, f)
                    if path not in sys.path:
                        sys.path.insert(0, path)
            import yt_dlp
            return yt_dlp
        raise


def extract_audio(url):
    """
    Extrae la mejor fuente de audio para una URL.
    Retorna un dict: { 'url': str, 'format': str, 'abr': int }
    """
    yt_dlp = _get_yt_dlp()

    ydl_opts = {
        'format': 'bestaudio/best',
        'quiet': True,
        'no_warnings': True,
        'skip_download': True,
        'extract_flat': False,
        'nocheckcertificate': True,
        'geo_bypass': True,
        'socket_timeout': 15,
    }

    with yt_dlp.YoutubeDL(ydl_opts) as ydl:
        info = ydl.extract_info(url, download=False)

    if info is None:
        raise RuntimeError("yt-dlp returned no info for: " + url)

    stream_url = info.get('url', '')
    if not stream_url:
        # Try to find from requested_formats
        formats = info.get('requested_formats', [])
        for f in formats:
            if f.get('acodec', 'none') != 'none':
                stream_url = f.get('url', '')
                break
        if not stream_url and formats:
            stream_url = formats[0].get('url', '')

    return {
        'url': stream_url,
        'format': info.get('ext', info.get('format', 'unknown')),
        'abr': int(info.get('abr', 0) or 0),
        'title': info.get('title', ''),
        'uploader': info.get('uploader', ''),
        'duration': int(info.get('duration', 0) or 0),
        'thumbnail': info.get('thumbnail', ''),
    }


def search_tracks(query, max_results=20):
    """
    Busca canciones usando yt-dlp (ytsearch).
    Retorna un dict: { 'entries': [{ title, uploader, duration, thumbnail, webpage_url }] }
    """
    yt_dlp = _get_yt_dlp()

    ydl_opts = {
        'quiet': True,
        'no_warnings': True,
        'skip_download': True,
        'extract_flat': True,
        'nocheckcertificate': True,
        'geo_bypass': True,
        'socket_timeout': 15,
        'default_search': 'ytsearch' + str(max_results),
    }

    with yt_dlp.YoutubeDL(ydl_opts) as ydl:
        info = ydl.extract_info(query, download=False)

    if info is None:
        return {'entries': []}

    raw_entries = info.get('entries', [])
    entries = []
    for entry in raw_entries:
        if entry is None:
            continue
        entries.append({
            'title': entry.get('title', 'Sin título'),
            'uploader': entry.get('uploader', entry.get('channel', '')),
            'duration': int(entry.get('duration', 0) or 0),
            'thumbnail': entry.get('thumbnail', entry.get('thumbnails', [{}])[-1].get('url', '') if entry.get('thumbnails') else ''),
            'webpage_url': entry.get('webpage_url', entry.get('url', '')),
        })

    return {'entries': entries}
