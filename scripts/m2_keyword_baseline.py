"""Zero-network keyword baseline on the 12 manually labeled, synthetic M2 requirements."""
from collections import Counter
import json
from pathlib import Path


cases = json.loads((Path(__file__).resolve().parents[1] / 'samples/m2/labeled-cases.json').read_text('utf-8-sig'))
counts = Counter()
checked = correct = false_supported = 0
for case in cases:
    for row in case['jd']:
        pred = 'supported' if row['keyword'].casefold() in case['resume'].casefold() else 'not_found'
        counts[row['label'], pred] += 1
        checked += 1
        correct += pred == row['label']
        false_supported += pred == 'supported' and row['label'] != 'supported'
print(f'Keyword baseline (given gold terms; no requirement extraction): {correct}/{checked} correct; {false_supported} incorrectly supported')
for (truth, predicted), count in sorted(counts.items()):
    print(f'{truth} -> {predicted}: {count}')
