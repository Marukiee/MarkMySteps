#!/usr/bin/env python3
"""Rewrite SVG files so the iPhone draws them as a browser does.

The iPhone draws asset-catalog SVGs itself, and that renderer gets two things wrong
that the flags use a lot:

- It skips <use>: China's flag came out plain red, without its stars. A <use>
  becomes a <g> carrying the use's own attributes and transform (plus its x and y),
  with a copy of the element it referenced inside. Repeated until none is left, so
  a use inside a copied part is resolved too.
- A clip-path on an element that also has a transform is applied without that
  transform: Tanzania showed a green corner and nothing else. The transform moves
  to a <g> around the element, which means the same and draws right.

    python3 tools/ios-svg-fix.py apps/ios-native/MarkMySteps/Assets.xcassets/Flags/*/*.svg
"""
import copy
import sys
import xml.etree.ElementTree as ET

SVG = 'http://www.w3.org/2000/svg'
XLINK = 'http://www.w3.org/1999/xlink'
ET.register_namespace('', SVG)
ET.register_namespace('xlink', XLINK)
HREFS = (f'{{{XLINK}}}href', 'href')
SKIP = set(HREFS) | {'x', 'y', 'width', 'height'}


def inline(path: str) -> int:
    tree = ET.parse(path)
    root = tree.getroot()
    done = 0
    for _ in range(20):
        ids = {e.get('id'): e for e in root.iter() if e.get('id')}
        parents = {child: parent for parent in root.iter() for child in parent}
        uses = [e for e in root.iter() if e.tag == f'{{{SVG}}}use']
        if not uses:
            break
        for use in uses:
            ref = next((use.get(h) for h in HREFS if use.get(h)), None)
            target = ids.get(ref[1:]) if ref and ref.startswith('#') else None
            parent = parents.get(use)
            if target is None or parent is None:
                raise SystemExit(f'{path}: cannot resolve {ref}')
            group = ET.Element(f'{{{SVG}}}g')
            for key, value in use.attrib.items():
                if key not in SKIP:
                    group.set(key, value)
            x, y = use.get('x', '0'), use.get('y', '0')
            if x not in ('0', '') or y not in ('0', ''):
                move = f'translate({x} {y})'
                group.set('transform', f"{group.get('transform', '')} {move}".strip())
            part = copy.deepcopy(target)
            part.attrib.pop('id', None)
            if part.tag == f'{{{SVG}}}symbol':
                part.tag = f'{{{SVG}}}g'
                part.attrib.pop('viewBox', None)
            group.append(part)
            index = list(parent).index(use)
            parent.remove(use)
            parent.insert(index, group)
            done += 1
    else:
        raise SystemExit(f'{path}: uses keep referring to each other')
    parents = {child: parent for parent in root.iter() for child in parent}
    for element in list(root.iter()):
        if 'clip-path' in element.attrib and 'transform' in element.attrib and element in parents:
            parent = parents[element]
            group = ET.Element(f'{{{SVG}}}g', {'transform': element.attrib.pop('transform')})
            index = list(parent).index(element)
            parent.remove(element)
            group.append(element)
            parent.insert(index, group)
            done += 1
    if done:
        tree.write(path, encoding='unicode', xml_declaration=False)
    return done


if __name__ == '__main__':
    total = 0
    for name in sys.argv[1:]:
        count = inline(name)
        if count:
            print(f'{name}: {count}')
            total += count
    print(f'{total} changes')
