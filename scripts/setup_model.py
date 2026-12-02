from pathlib import Path
import urllib.request, zipfile, tempfile, shutil, uuid
root = Path(__file__).resolve().parents[1]
dest = root / 'app/src/main/assets/model-en-us'
if (dest / 'am/final.mdl').is_file() and (dest / 'uuid').is_file():
    print('Model already installed:', dest)
    raise SystemExit(0)
url = 'https://alphacephei.com/vosk/models/vosk-model-small-en-us-0.15.zip'
with tempfile.TemporaryDirectory() as temp:
    temp = Path(temp)
    archive = temp / 'model.zip'
    print('Downloading official Vosk English model (~40 MB)...', flush=True)
    urllib.request.urlretrieve(url, archive)
    with zipfile.ZipFile(archive) as z:
        for entry in z.infolist():
            target = (temp / entry.filename).resolve()
            if not target.is_relative_to(temp.resolve()):
                raise ValueError('Unexpected ZIP path')
        z.extractall(temp)
    source = temp / 'vosk-model-small-en-us-0.15'
    if not (source / 'am/final.mdl').exists(): raise RuntimeError('Invalid model archive')
    if dest.exists(): shutil.rmtree(dest)
    shutil.copytree(source, dest)
    (dest / 'uuid').write_text(str(uuid.uuid4()), encoding='utf-8')
print('Model ready:', dest)
