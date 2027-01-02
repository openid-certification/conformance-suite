#!/usr/bin/env python3
"""Check shared skill layout from Git objects, independent of the checkout OS.

At each root or nested skill scope, Claude's project skill directory must
contain only same-name relative links to canonical .agents/skills directories.
Canonical skill files must be regular tracked files, not symlinks or gitlinks.
Provider-specific settings outside skill directories are not checked. Generic
skills need not have Claude adapters.
"""
import argparse
import subprocess
import sys


REGULAR_FILE_MODES = {b'100644', b'100755'}


def git(*args):
    return subprocess.check_output(['git', *args], stderr=subprocess.PIPE)


def display(path):
    # Escape arbitrary path/blob bytes so a malformed tree cannot forge log lines.
    return repr(path.decode('utf-8', errors='backslashreplace'))


def check_tree(tree):
    entries = {}
    # Enumerate the entire tree so nested and case-variant skill paths cannot
    # evade a root-only or case-sensitive Git pathspec.
    for record in git('ls-tree', '-rz', '--full-tree', tree).split(b'\0'):
        if record:
            metadata, path = record.split(b'\t', 1)
            mode, kind, oid = metadata.split()
            entries[path] = (mode, kind, oid)

    errors = []
    for path, (mode, kind, oid) in entries.items():
        parts = path.split(b'/')
        for i, part in enumerate(parts):
            provider = part.lower()
            if provider not in (b'.claude', b'.agents'):
                continue
            # Recursive ls-tree lists only leaves, so a leaf at either of
            # these directory paths can conceal the actual skill tree.
            if i + 1 == len(parts):
                errors.append(f'{display(path)} must be a tracked directory, not a file, symlink or gitlink')
                continue
            skills = parts[i + 1]
            if skills.lower() != b'skills':
                continue  # Provider settings and other non-skill paths are not checked.
            if part != provider or skills != b'skills':
                errors.append(f'{display(path)} uses a case-variant skill directory; use lowercase '
                              '.claude/skills or .agents/skills')
                continue
            if i + 2 == len(parts):
                errors.append(f'{display(path)} must be a tracked skill directory, not a file, symlink or gitlink')
                continue

            if provider == b'.agents':
                if mode not in REGULAR_FILE_MODES or kind != b'blob':
                    errors.append(f'{display(path)} must be a tracked regular file; portable skills '
                                  'cannot contain symlinks or gitlinks')
                continue

            # Only a single directory alias (not its contents) may be tracked
            # under .claude/skills at this scope.
            name = parts[i + 2]
            if i + 3 != len(parts) or mode != b'120000' or kind != b'blob':
                errors.append(f'{display(path)} must be a same-name skill directory symlink; '
                              'keep implementations under .agents/skills/')
                continue

            expected = b'../../.agents/skills/' + name
            target = git('cat-file', 'blob', oid.decode('ascii'))
            if target != expected:
                errors.append(f'{display(path)} must link to {display(expected)}, '
                              f'not {display(target)}')
                continue

            canonical = b'/'.join(parts[:i] + [b'.agents', b'skills', name, b'SKILL.md'])
            entry = entries.get(canonical)
            if entry is None or entry[0] not in REGULAR_FILE_MODES or entry[1] != b'blob':
                errors.append(f'{display(path)} requires a tracked regular file at {display(canonical)}')

    return errors


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--index', action='store_true',
                        help='check the staged tree rather than committed HEAD (for pre-commit)')
    args = parser.parse_args()
    label = 'staged index' if args.index else 'committed HEAD'
    try:
        # write-tree resolves exactly the proposed commit, respecting the active
        # GIT_INDEX_FILE and rejecting unresolved conflicts. It does not update
        # refs or the working tree; only CI's default mode reads HEAD.
        tree = git('write-tree').strip().decode('ascii') if args.index else 'HEAD'
        errors = check_tree(tree)
    except (OSError, subprocess.CalledProcessError) as exc:
        print(f'Unable to inspect agent skill tree ({label}): {exc}', file=sys.stderr)
        return 2
    if errors:
        print(f'Agent skill portability check failed ({label}):', file=sys.stderr)
        for error in errors:
            print(f'  - {error}', file=sys.stderr)
        return 1
    print(f'Agent skill portability check passed ({label}).')
    return 0


if __name__ == '__main__':
    sys.exit(main())
