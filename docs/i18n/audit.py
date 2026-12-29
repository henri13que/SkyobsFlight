"""Check Android localization resources and literal tr pairs without Gradle."""
from pathlib import Path
import json
import re
import xml.etree.ElementTree as ET

MAIN = Path(__file__).resolve().parents[2] / 'app/src/main'
RES = MAIN / 'res'
DIRS = dict(zip('ru en hr bs cnr-Latn cnr-Cyrl sr-Latn sr de es'.split(),
                'values values-en values-hr values-bs values-bs-rME values-sr-rME values-b+sr+Latn values-sr values-de values-es'.split()))
PAIR = re.compile(r'\btr\(\s*"((?:[^"\\]|\\.)*)"\s*,\s*"((?:[^"\\]|\\.)*)"\s*,?\s*\)')
FORMAT = re.compile(r'%(?:\d+\$)?[-#+0,(]*\d*(?:\.\d+)?[a-zA-Z%]')
errors = []


def placeholders(text):
    return sorted(FORMAT.findall(text))


def xml_strings(folder):
    result = {}
    for path in (RES / folder).glob('*.xml'):
        for entry in ET.parse(path).getroot():
            if entry.tag not in ('string', 'string-array', 'plurals') or entry.get('translatable') == 'false':
                continue
            for i, part in enumerate([entry] if entry.tag == 'string' else entry):
                key = (entry.get('name'), part.get('quantity', str(i)))
                if key in result:
                    errors.append((folder, key, 'duplicate'))
                result[key] = ''.join(part.itertext())
    return result


def check(lang, key, value, base):
    if not value and base:
        errors.append((lang, key, 'empty'))
    elif placeholders(value) != placeholders(base):
        errors.append((lang, key, 'placeholder mismatch'))
    if value and re.search(r'%\d+\$[+.\d]*[а-я]|скyобс|\\[нур]', value, re.I):
        errors.append((lang, key, 'corrupted format, extension or escape'))


def decode(literal):
    return json.loads('"' + literal.replace(r'\$', '$') + '"')


def boarding_pass_keys():
    models = next((MAIN / 'java').rglob('BoardingPassModels.kt')).read_text('utf8')
    decoders = models.split('internal object BcbpCodes', 1)[1].split('internal fun formatBaggageAllowanceRu', 1)[0]
    keys = {'piece', 'pieces', 'kg', 'lb', 'Not listed on pass', 'No checked bag'}
    for english_table in re.findall(r'if \(english\) when \(c\) \{(.*?)\} else when', decoders, re.S):
        keys.update(re.findall(r'"[A-Z0-9]" -> "([^"]+)"', english_table))
    return keys


def audit():
    base = xml_strings('values')
    keys = set()
    restricted = set()
    for path in (MAIN / 'java').rglob('*.kt'):
        for raw_ru, raw_en in PAIR.findall(path.read_text('utf8')):
            # Known visa texts with runtime values are restricted to RU/EN.
            if re.search(r'(?<!\\)\$', raw_en):
                if path.stem in ('VisaRules', 'VisaPdfExporter'):
                    restricted.add(raw_en)
                else:
                    errors.append((path.name, raw_en, 'interpolation before lookup'))
                continue
            ru, en = decode(raw_ru), decode(raw_en)
            check('en', en, en, ru)
            keys.add(en)
    pass_keys = boarding_pass_keys()
    for lang, folder in DIRS.items():
        strings = xml_strings(folder)
        for key in base.keys() ^ strings.keys():
            errors.append((lang, key, 'XML key mismatch'))
        for key in base.keys() & strings.keys():
            check(lang, key, strings[key], base[key])
        if lang not in ('ru', 'en'):
            table = json.loads((MAIN / 'resources/i18n' / f'tr-{lang}.json').read_text('utf8'))
            for key in keys | pass_keys:
                check(lang, key, table.get(key), key)
        print(lang, len(strings), 'XML entries')
    print(len(keys), 'distinct literal pairs by English key,', len(restricted), 'restricted dynamic visa templates')
    print(len(pass_keys), 'boarding pass and baggage catalog keys')
    for issue in errors[:25]:
        print(issue)
    if errors:
        raise SystemExit(f'{len(errors)} localization issues')


if __name__ == '__main__':
    audit()
