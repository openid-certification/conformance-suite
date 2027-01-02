"""Exercise the CI guard against real committed Git trees, not checkout files."""
import os
import pathlib
import subprocess
import sys
import tempfile
import unittest

CHECK = pathlib.Path(__file__).with_name('check_agent_skill_portability.py')


class AgentSkillPortabilityTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.repo = pathlib.Path(self.temp.name)
        self.env = {k: v for k, v in os.environ.items() if not k.startswith('GIT_')}
        self.env.update(GIT_CONFIG_NOSYSTEM='1', GIT_CONFIG_GLOBAL=os.devnull)
        self.git('init', '-q')

    def git(self, *args, data=None):
        return subprocess.check_output(['git', *args], cwd=self.repo, input=data,
                                       stderr=subprocess.STDOUT, env=self.env).strip().decode()

    def add(self, path, mode='100644', content=b'---\nname: example\n---\n'):
        oid = self.git('hash-object', '-w', '--stdin', data=content)
        self.git('update-index', '--add', '--cacheinfo', f'{mode},{oid},{path}')

    def commit(self):
        self.git('-c', 'user.name=Fixture', '-c', 'user.email=fixture@example.invalid',
                 '-c', 'commit.gpgsign=false', '-c', f'core.hooksPath={os.devnull}',
                 'commit', '-qm', 'fixture')

    def check(self, *args, cwd=None):
        return subprocess.run([sys.executable, str(CHECK), *args], cwd=cwd or self.repo,
                              capture_output=True, text=True, env=self.env)

    def alias(self, name='example', target=None):
        if target is None:
            target = f'../../.agents/skills/{name}'.encode()
        self.add(f'.claude/skills/{name}', '120000', target)

    def valid(self):
        self.add('.agents/skills/example/SKILL.md')
        self.alias()

    def assert_rejected(self, message, *args):
        result = self.check(*args)
        self.assertEqual(result.returncode, 1, result.stdout + result.stderr)
        self.assertIn(message, result.stderr)

    def test_valid_alias_and_provider_specific_settings(self):
        self.valid()
        self.add('.claude/settings.json', content=b'{}')
        self.add('.agents/skills/codex-only/SKILL.md')
        self.commit()
        self.assertEqual(self.check().returncode, 0)

    def test_no_aliases_is_allowed(self):
        self.add('.agents/skills/generic/SKILL.md')
        self.add('.claude/settings.json', content=b'{}')
        self.commit()
        self.assertEqual(self.check().returncode, 0)

    def test_rejects_regular_claude_only_skill(self):
        self.add('.claude/skills/legacy/SKILL.md')
        self.commit()
        self.assert_rejected('.claude/skills/legacy/SKILL.md')

    def test_rejects_wrong_same_name_alias_target(self):
        self.add('.agents/skills/example/SKILL.md')
        self.add('.agents/skills/other/SKILL.md')
        self.alias(target=b'../../.agents/skills/other')
        self.commit()
        self.assert_rejected('../../.agents/skills/example')

    def test_rejects_dangling_alias(self):
        self.alias()
        self.commit()
        self.assert_rejected('.agents/skills/example/SKILL.md')

    def test_rejects_canonical_skill_that_is_itself_a_symlink(self):
        self.add('.agents/skills/other/SKILL.md')
        self.add('.agents/skills/example/SKILL.md', '120000', b'../other/SKILL.md')
        self.alias()
        self.commit()
        self.assert_rejected('.agents/skills/example/SKILL.md')

    def test_checks_committed_tree_not_staged_files(self):
        self.valid()
        self.commit()
        self.add('.claude/skills/uncommitted/SKILL.md')
        self.assertEqual(self.check().returncode, 0)

    def test_rejects_symlink_for_entire_claude_skills_directory(self):
        self.add('.claude/skills', '120000', b'../.agents/skills')
        self.commit()
        self.assert_rejected('.claude/skills')

    def test_rejects_symlink_for_entire_claude_directory(self):
        self.add('.claude', '120000', b'elsewhere')
        self.commit()
        self.assert_rejected('.claude')

    def test_rejects_alias_blob_with_trailing_newline(self):
        self.add('.agents/skills/example/SKILL.md')
        self.alias(target=b'../../.agents/skills/example\n')
        self.commit()
        self.assert_rejected('../../.agents/skills/example')


    def test_index_rejects_staged_claude_only_skill(self):
        self.valid()
        self.commit()
        self.add('.claude/skills/uncommitted/SKILL.md')
        self.assertEqual(self.check().returncode, 0)
        self.assert_rejected('.claude/skills/uncommitted/SKILL.md', '--index')

    def test_index_accepts_staged_repair_of_legacy_skill(self):
        self.add('.claude/skills/example/SKILL.md')
        self.commit()
        self.git('update-index', '--force-remove', '.claude/skills/example/SKILL.md')
        self.valid()
        self.assert_rejected('.claude/skills/example/SKILL.md')
        self.assertEqual(self.check('--index').returncode, 0)

    def test_check_from_nested_working_directory(self):
        self.valid()
        self.add('.claude/skills/legacy/SKILL.md')
        self.commit()
        cwd = self.repo / 'nested'
        cwd.mkdir()
        result = self.check(cwd=cwd)
        self.assertEqual(result.returncode, 1, result.stdout + result.stderr)
        self.assertIn('.claude/skills/legacy/SKILL.md', result.stderr)

    def test_rejects_case_variant_claude_directory(self):
        self.add('.Claude/skills/legacy/SKILL.md')
        self.commit()
        self.assert_rejected('.Claude/skills/legacy/SKILL.md')

    def test_rejects_case_variant_skill_directory(self):
        self.add('.claude/Skills/legacy/SKILL.md')
        self.commit()
        self.assert_rejected('.claude/Skills/legacy/SKILL.md')

    def test_rejects_case_variant_shared_directory(self):
        self.add('.Agents/skills/example/SKILL.md')
        self.commit()
        self.assert_rejected('.Agents/skills/example/SKILL.md')

    def test_rejects_nested_claude_only_skill(self):
        self.add('frontend/.claude/skills/legacy/SKILL.md')
        self.commit()
        self.assert_rejected('frontend/.claude/skills/legacy/SKILL.md')

    def test_accepts_valid_nested_alias(self):
        self.add('frontend/.agents/skills/example/SKILL.md')
        self.add('frontend/.claude/skills/example', '120000', b'../../.agents/skills/example')
        self.commit()
        self.assertEqual(self.check().returncode, 0)

    def test_rejects_symlink_helper_in_canonical_skill(self):
        self.valid()
        self.add('.agents/skills/example/helper.py', '120000', b'/tmp/external-helper.py')
        self.commit()
        self.assert_rejected('.agents/skills/example/helper.py')

    def test_rejects_unaliased_symlinked_canonical_skill(self):
        self.add('.agents/skills/example/SKILL.md', '120000', b'/tmp/SKILL.md')
        self.commit()
        self.assert_rejected('.agents/skills/example/SKILL.md')

    def test_rejects_symlinked_agents_root_even_without_aliases(self):
        self.add('.agents', '120000', b'elsewhere')
        self.commit()
        self.assert_rejected('.agents')

    def test_rejects_symlinked_shared_skills_directory(self):
        self.add('.agents/skills', '120000', b'elsewhere')
        self.commit()
        self.assert_rejected('.agents/skills')


if __name__ == '__main__':
    unittest.main()
