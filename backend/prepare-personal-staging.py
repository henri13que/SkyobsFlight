"""Generate a personal-key-only entry in the isolated staging checkout."""
from pathlib import Path
import json

backend = Path(__file__).resolve().parent
target = backend.parent / 'build/skyobs-encore-staging'
assert (target / '.git').is_dir()
assert json.loads((target / 'encore.app.json').read_text())['id'] == 'skyobs-backend-9g2i'
entry = Path('flight/encore.service.ts')
src = (backend / entry).read_text()
start = src.index('const bot=secret(')
end = src.index('const optional=', start)
src = src[:start] + """// Personal staging. No cloud credentials, shared quota or Telegram sessions.
const bot=()=>'',users=()=>'',rapid=()=>'',oag=()=>'',yandex=()=>''
""" + src[end:]
src = src.replace("import {secret} from '@encore.dev/sdk/config'\n", '')
src = src.replace('personalOag:true','personalOag:true,telegram:false')
assert 'secret(' not in src
(target / entry).write_bytes(src.encode())
