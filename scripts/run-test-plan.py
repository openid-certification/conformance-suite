#!/usr/bin/env python3

import argparse
import asyncio
import datetime
import fnmatch
import json
import os
import re
import subprocess
import sys
import time
import traceback
import urllib.parse
import urllib.request

from conformance import Conformance, ModuleInterruptedError, ServerUnavailableError, UnrecoverableHTTPError
from test_plan_parser import test_plan

# Track server restart detections across all test modules
restart_detections = []

# Circuit breaker: abort the whole run once this many modules in a row fail to
# run to completion with no intervening success. A single such failure already
# makes the run fail, so this only makes a doomed run against a dead/flapping
# server abort in minutes rather than grinding retries until the CI job timeout.
consecutive_module_failures = []
max_consecutive_failures = int(os.getenv('CONFORMANCE_MAX_CONSECUTIVE_FAILURES', '3'))


class ServerUnhealthyError(Exception):
    """Deliberate whole-run abort from the consecutive-failure circuit breaker."""


def record_module_did_not_complete(module_with_variants):
    # Raising here propagates into queue_worker, which ends the process
    consecutive_module_failures.append(module_with_variants)
    if len(consecutive_module_failures) >= max_consecutive_failures:
        raise ServerUnhealthyError('Aborting run: {} consecutive test modules did not run to completion ({}); the reason for each is shown above. The remaining modules were not run.'.format(
            len(consecutive_module_failures), ', '.join(consecutive_module_failures))) from None

# Modules list here are deliberately not run, as they have known problems
# Can be overriden by using the 'selected_modules' mechanism, as is done to run the dcr happy path test in the OP against RP tests
ignored_modules = [
    # see https://gitlab.com/openid/conformance-suite/-/issues/837
    "oidcc-client-test-signing-key-rotation-just-before-signing",
    "oidcc-client-test-signing-key-rotation",
    # we have never created a test client that does the dcr process; however there is a test for it in the OP-against-RP tests
    "fapi1-advanced-final-client-brazildcr-happypath-test"
]

# Wrapper that adds timestamps to the start of our output
#
# This is mainly useful when the test is running inside gitlab, so we can see what exact time each step happened at
class timestamp_filter:
    # pending_output stores any output passed to write where a \n has not yet been found
    pending_output = ''
    def write(self, message):
        output = self.pending_output + message
        (output, newline, self.pending_output) =  output.rpartition('\n')
        # test for the newline, not for text before it, so that print() gives a blank line
        if newline:
            timestamp = time.strftime("%Y-%m-%d %X")
            output = timestamp + " " + output.replace("\n", "\n"+timestamp+" ")
            print(output, file=sys.__stdout__)
            sys.__stdout__.flush()
    def flush(self):
        pass

sys.stdout = timestamp_filter()


# If testmodule has variants, return a string form like used on our command line
# e.g.
# oidcc-server[client_auth_type=client_secret_basic][response_mode=default][response_type=code]
# This is useful for using as a dictionary key for storing results
def get_string_name_for_module_with_variant(moduledict):
    name = moduledict['testModule']
    variants = moduledict.get('variant')
    if variants != None:
        for v in sorted(variants.keys()):
            name += "[{}={}]".format(v, variants[v])
    return name


def maybe_add_scenario_suffix_to_description(parsed_config, test_plan_obj):
    test = test_plan_obj.get("test", {})
    op_test = test_plan_obj.get("op_test")

    # Add a stable suffix only when module selection is used, which is where
    # duplicate descriptions commonly occur (OP/RP paired runs, or OP plans
    # launched multiple times with different module subsets).
    has_selected_modules = bool(test.get("modules")) or bool((op_test or {}).get("modules"))
    if not has_selected_modules:
        return parsed_config

    description = parsed_config.get("description")
    if not description:
        return parsed_config

    # Build a human-readable suffix from the fields that disambiguate.
    # Keeping these as plain text (instead of hashing) lets compare-results
    # do fuzzy matching when modules or configs are renamed.
    parts = []
    test_modules = sorted(test.get("modules") or [])
    if test_modules:
        parts.append(",".join(test_modules))
    if op_test:
        config_file = op_test.get("config_file") or ""
        config_base = os.path.splitext(os.path.basename(config_file))[0] if config_file else ""
        if config_base:
            parts.append(config_base)
        op_modules = sorted(op_test.get("modules") or [])
        if op_modules:
            parts.append(",".join(op_modules))

    if parts:
        parsed_config["description"] = "{} [{}]".format(description, ":".join(parts))

    return parsed_config


def abort_run():
    # sys.exit() inside a queue worker task makes asyncio print 'Task exception was never retrieved' and two
    # more tracebacks as the event loop is torn down, burying the message that explains the abort
    for stream in (sys.stdout, sys.stderr, sys.__stdout__, sys.__stderr__):
        stream.flush()
    os._exit(1)


async def print_interruption_cause(module_id):
    # Only result, src and msg: job logs are public and an entry's other fields can hold keys from the test configuration
    try:
        log = await conformance.get_test_log(module_id)
    except Exception as e:
        print('  (could not fetch the test log to show why: {})'.format(e))
        print()
        return
    causes = [entry for entry in log if entry.get('result') in ('FAILURE', 'INTERRUPTED')]
    if not causes:
        print('  (the test log has no FAILURE or INTERRUPTED entry)')
    for entry in causes[-5:]:
        msg = ' '.join(str(entry.get('msg', '')).split())
        if len(msg) > 500:
            msg = msg[:500] + '...'
        label = '{:<11}'.format(entry['result'])
        print('  {} {}: {}'.format(failure(label) if entry['result'] == 'FAILURE' else warning(label), entry.get('src'), msg))
    print()


async def queue_worker(q):
    while True:
        code = await q.get()
        try:
            await code
        except ServerUnhealthyError as e:
            # deliberate circuit-breaker abort - the message is the whole story, no traceback
            print(failure(str(e)))
            abort_run()
        except Exception as e:
            # log and ignore all exceptions, as run_queue otherwise locks up
            print()
            print(failure('Exception caught in queue_worker:'))
            traceback.print_exc()
            abort_run()
        finally:
            q.task_done()

async def run_queue(q, parallel_jobs):
    workers = [asyncio.create_task(queue_worker(q)) for _ in range(parallel_jobs)]
    await q.join()  # wait for all tasks to be processed
    print("queue done, cancelling workers")
    for worker in workers:
        worker.cancel()
    print("workers cancelled, gathering")
    await asyncio.gather(*workers, return_exceptions=True)
    print("workers gathered")

UNRESOLVED_KEY_PLACEHOLDER = re.compile(r'\{([\w.-]+\.(?:crt|key|pem|json))\}')

def substitute_key_placeholders(json_config, client_certs, config_file):
    """Replace each {filename} with the contents of that file from the certs-keys directories."""
    for k, v in client_certs.items():
        json_config = json_config.replace('{' + k + '}', v)
    missing = sorted(set(UNRESOLVED_KEY_PLACEHOLDER.findall(json_config)))
    if missing:
        # Name the files only: the configuration can hold keys and this ends up in the job log.
        raise Exception(
            "Configuration file '{}' references {}, not found in scripts/certs-keys/ or in "
            "../conformance-suite-private/certs-keys/ - is conformance-suite-private checked out "
            "next to this repository and up to date?".format(
                config_file, ', '.join('{' + m + '}' for m in missing)))
    return json_config

async def run_test_plan(test_plan_obj, config_file, output_dir, client_certs):
    test_plan = test_plan_obj['test']['test_name']
    print("Running plan '{}' with configuration file '{}'".format(test_plan, config_file))
    with open(config_file) as f:
        json_config = f.read()
    # Use this for URLs whose host must match externally published metadata, such as issuer.
    external_base_url = os.environ.get('EXTERNAL_URL') or os.environ['CONFORMANCE_SERVER']
    if not external_base_url.endswith('/'):
        external_base_url += '/'
    json_config = json_config.replace('{BASEURL}', os.environ['CONFORMANCE_SERVER'])
    json_config = json_config.replace('{EXTERNALBASEURL}', external_base_url)
    json_config = json_config.replace('{LOCALBASEURL}', os.environ.get('CONFORMANCE_SERVER_LOCAL', os.environ['CONFORMANCE_SERVER']))
    json_config = json_config.replace('{HOSTNAME}', urllib.parse.urlsplit(os.environ['CONFORMANCE_SERVER']).hostname)
    json_config = json_config.replace('{BASEURLMTLS}', os.environ['CONFORMANCE_SERVER_MTLS'])

    json_config = substitute_key_placeholders(json_config, client_certs, config_file)

    test_plan_name = test_plan
    variant = test_plan_obj["test"]["variants"] if "variants" in test_plan_obj["test"] else {}
    selected_modules = test_plan_obj["test"]["modules"] if "modules" in test_plan_obj["test"] else []
    op_plan = test_plan_obj["op_test"] if "op_test" in test_plan_obj else None
    brazil_client_scope = ''
    if variant != None and 'brazil_client_scope' in variant.keys():
        brazil_client_scope = variant['brazil_client_scope']
        del variant['brazil_client_scope']
    parsed_config = json.loads(json_config)
    parsed_config = maybe_add_scenario_suffix_to_description(parsed_config, test_plan_obj)
    json_config = json.dumps(parsed_config)
    test_plan_info = await conformance.create_test_plan(test_plan_name, json_config, variant)
    plan_id = test_plan_info['id']
    parallel_jobs = 3
    if args.no_parallel:
        parallel_jobs = 1
        print("{}: no-parallel command line argument passed - not running tests within this plan in parallel".format(plan_id))
    elif "alias" in parsed_config:
        parallel_jobs = 1
        print("{}: Config '{}' contains alias '{}' - not running tests within this plan in parallel. If the test supports dynamic client registration and you have enabled it, you can remove the alias from your configuration file to speed up tests.".format(plan_id, config_file, parsed_config["alias"]))
    elif args.no_parallel_for_no_alias:
        parallel_jobs = 1
        print("{}: no-parallel-for-no-alias command line argument passed - not running tests within this plan in parallel".format(plan_id))
    if selected_modules == None or len(selected_modules) == 0:
        plan_modules = [module for module in test_plan_info['modules'] if module['testModule'] not in ignored_modules]
    else:
        remaining = list(selected_modules)
        plan_modules = []
        for module in test_plan_info['modules']:
            if module['testModule'] in remaining:
                remaining.remove(module['testModule'])
                plan_modules.append(module)
    if len(plan_modules) == 0:
        raise Exception("No modules to test in " + test_plan_name)

    plan_number = test_plan_obj.get("plan_number", 0)
    print("\nRunning plan [{}] {} ...".format(plan_number, test_plan))

    # Filter modules if --rerun specifies module-level filtering for this plan
    if plan_number in rerun_module_filters:
        mod_filter = rerun_module_filters[plan_number]
        max_mod = len(plan_modules)
        for mn in mod_filter:
            if mn < 1 or mn > max_mod:
                print("Error: --rerun module number {}:{} is out of range (1-{})".format(plan_number, mn, max_mod))
                sys.exit(1)
        plan_modules = [mod for i, mod in enumerate(plan_modules, 1) if i in mod_filter]
        print("  Filtered to {} module(s)".format(len(plan_modules)))
    print("")

    test_info = {}  # key is module name
    test_time_taken = {}  # key is module_id
    overall_start_time = time.time()
    plan_results = []
    test_info["test_plan_name"] = test_plan_name
    print('Created test plan, new id: {}'.format(plan_id))
    print('{}plan-detail.html?plan={}'.format(api_url_base, plan_id))
    print('{:d} modules to test:\n{}\n'.format(len(plan_modules), '\n'.join('  [{}:{}] {}'.format(plan_number, i, mod['testModule']) for i, mod in enumerate(plan_modules, 1))))
    queue = asyncio.Queue()
    for moduledict in plan_modules:
        queue.put_nowait(run_test_module(moduledict, plan_id, test_info, test_time_taken, variant, op_plan, plan_results, output_dir, brazil_client_scope, parsed_config, client_certs))
    await run_queue(queue, parallel_jobs)

    overall_time = time.time() - overall_start_time
    filename = None
    if output_dir != None:
        start_time_for_save = time.time()
        filename = await conformance.exportjson(plan_id, output_dir)
        print('results saved to "{}" in {:.1f} seconds'.format(filename, time.time() - start_time_for_save))
    print('\n\n')
    plan_results.append({
        'test_plan': test_plan,
        'config_file': config_file,
        'plan_id': plan_id,
        'plan_modules': plan_modules,
        'test_info': test_info,
        'test_time_taken': test_time_taken,
        'overall_time': overall_time,
        'plan_number': plan_number,
        'export_filename': filename
    })
    return plan_results


async def run_test_module(moduledict, plan_id, test_info, test_time_taken, variant, op_plan, plan_results, output_dir, brazil_client_scope, parsed_config, client_certs):
    module=moduledict['testModule']
    module_with_variants = get_string_name_for_module_with_variant(moduledict)
    test_start_time = time.time()
    module_id = ''
    module_info = {}

    max_attempts = int(os.getenv('CONFORMANCE_RESTART_RETRIES', '2')) + 1

    for attempt in range(1, max_attempts + 1):
        attempt_plan_results = []
        try:
            if attempt > 1:
                print('Possible server restart during module {} (attempt {}), waiting for server and retrying...'.format(
                    module_with_variants, attempt))
                await conformance.wait_for_server_ready()
                module_id = ''
                module_info = {}

            print('Running test module: {}'.format(module_with_variants))
            test_module_info = await conformance.create_test_from_plan_with_variant(plan_id, module, moduledict.get('variant'))
            module_id = test_module_info['id']
            module_info['id'] = module_id
            test_info[get_string_name_for_module_with_variant(moduledict)] = module_info
            print('Created test module, new id: {}'.format(module_id))
            print('{}log-detail.html?log={}'.format(api_url_base, module_id))

            state = await conformance.wait_for_state(module_id, ["CONFIGURED", "WAITING", "FINISHED"])
            if state == "CONFIGURED":
                if module == 'oidcc-server-rotate-keys':
                    # This test needs manually started once the OP keys have been rotated; we can't actually do that
                    # but at least we can run the test and check it finishes even if it always fails.
                    print('Starting test')
                    await conformance.start_test(module_id)
                state = await conformance.wait_for_state(module_id, ["WAITING", "FINISHED"])

            if state == "WAITING":
                # If it's a client test, we need to run the client.
                if op_plan is not None and len(op_plan) > 0:
                    if op_plan["test_name"] == "sample-openid-client-nodejs":
                        client_metadata_defaults = op_plan["variants"] if "variants" in op_plan else {}
                        client_metadata_defaults_str = json.dumps(client_metadata_defaults)
                        alias = parsed_config["alias"]
                        os.environ['ISSUER'] = os.environ.get("CONFORMANCE_SERVER_LOCAL", os.environ["CONFORMANCE_SERVER"]) + "test/a/" + alias + "/"
                        os.putenv('CLIENT_METADATA_DEFAULTS', client_metadata_defaults_str)

                        other_environment_vars_for_script = op_plan["environment"] if "environment" in op_plan else {}
                        for envvarname, val in other_environment_vars_for_script.items():
                            os.putenv(envvarname, val)
                        # Pass module variant into VARIANT in environment for distinguishing oidcc-client tests which have the same module id
                        if moduledict.get('variant') != None:
                            variantstr = json.dumps({
                                **(moduledict.get('variant') or {}),
                                **variant
                            })
                        else:
                            variantstr = json.dumps(variant)
                        os.putenv('VARIANT', variantstr)
                        os.putenv('MODULE_NAME', module)
                        os.putenv('NODE_TLS_REJECT_UNAUTHORIZED','0')

                        subprocess.call(["npm", "run", "client"], cwd="./sample-openid-client-nodejs")

                        await conformance.wait_for_state(module_id, ["FINISHED"])
                    else:
                        # the 'client' is our own OP tests
                        restart_count_before = len(restart_detections)
                        attempt_plan_results.extend(await run_test_plan({"test":op_plan}, op_plan["config_file"], output_dir, client_certs))
                        if len(restart_detections) > restart_count_before:
                            # A server restart was detected while running the nested op_plan. The
                            # outer RP test module's alias registration is likely lost on the
                            # restarted server, so trigger the outer retry to recreate it.
                            raise ServerUnavailableError(
                                "Server restart detected during nested op_plan; outer RP test {} is likely stale".format(module_id))
                elif re.match(r'fapi-rw-id2-client-.*', module) or \
                    re.match(r'fapi1-advanced-final-client-.*', module):
                    print("FAPI client test: " + module + " " + json.dumps(variant))
                    if brazil_client_scope:
                        os.environ['BRAZIL_CLIENT_SCOPE'] = brazil_client_scope
                    profile = variant['fapi_profile']
                    alias = parsed_config["alias"]
                    client_auth_type = variant['client_auth_type']
                    if profile == "openbanking_ksa":
                        local_base = os.environ.get("CONFORMANCE_SERVER_LOCAL", os.environ["CONFORMANCE_SERVER"])
                        if client_auth_type == "mtls":
                            subprocess.call(["./ksa-rp-client", "--alias", "ksa-rp",
                                             "--clientid", "bc680915-bbd3-45d7-b3c6-2716f4d178ed",
                                             "--transportCert", "./model_bank/transport.crt",
                                             "--transportKey", "./model_bank/transport.key",
                                             "--signingKey", "./model_bank/signing.key",
                                             "--encryptionKey", "./model_bank/encryption.key",
                                             "--serverBaseUrl", local_base,
                                             "--serverBaseMtlsUrl", os.environ["CONFORMANCE_SERVER_MTLS"]], cwd="./ksa-rp-client/")
                        else:
                            subprocess.call(["./ksa-rp-client", "--alias", "ksa-rp",
                                             "--clientid", "bc680915-bbd3-45d7-b3c6-2716f4d178ed",
                                             "--transportCert", "./model_bank/transport.crt",
                                             "--transportKey", "./model_bank/transport.key",
                                             "--signingKey", "./model_bank/signing.key",
                                             "--encryptionKey", "./model_bank/encryption.key",
                                             "--serverBaseUrl", local_base,
                                             "--serverBaseMtlsUrl", os.environ["CONFORMANCE_SERVER_MTLS"],
                                             "--privateKeyAuth"], cwd="./ksa-rp-client/")
                    else:
                        os.environ['ISSUER'] = os.environ.get("CONFORMANCE_SERVER_LOCAL", os.environ["CONFORMANCE_SERVER"]) + "test/a/" + alias + "/"
                        os.environ['ACCOUNTS'] = 'test-mtls/a/' + alias + '/open-banking/v1.1/accounts'
                        os.environ['ACCOUNT_REQUEST'] = 'test/a/' + alias + '/open-banking/v1.1/account-requests'
                        os.environ['BRAZIL_CONSENT_REQUEST'] = 'test-mtls/a/' + alias + '/open-banking/consents/v3/consents'
                        os.environ['BRAZIL_PAYMENTS_CONSENT_REQUEST'] = 'test-mtls/a/' + alias + '/open-banking/payments/v5/consents'
                        os.environ['BRAZIL_ACCOUNTS_ENDPOINT'] = 'test-mtls/a/' + alias + '/open-banking/accounts/v2/accounts'
                        os.environ['BRAZIL_PAYMENT_INIT_ENDPOINT'] = 'test-mtls/a/' + alias + '/open-banking/payments/v5/pix/payments'

                        os.environ['FAPI_PROFILE'] = profile
                        if 'fapi_auth_request_method' in variant.keys() and variant['fapi_auth_request_method']:
                            os.environ['FAPI_AUTH_REQUEST_METHOD'] =  variant['fapi_auth_request_method']
                        else:
                            os.environ['FAPI_AUTH_REQUEST_METHOD'] = 'by_value'
                        if 'fapi_response_mode' in variant.keys() and variant['fapi_response_mode']:
                            os.environ['FAPI_RESPONSE_MODE'] =  variant['fapi_response_mode']
                        else:
                            os.environ['FAPI_RESPONSE_MODE'] = 'plain_response'
                        if 'fapi_client_type' in variant.keys() and variant['fapi_client_type']:
                            os.environ['FAPI_CLIENT_TYPE'] =  variant['fapi_client_type']
                        else:
                            os.environ['FAPI_CLIENT_TYPE'] = 'oidc'

                        os.environ['TEST_MODULE_NAME'] = module
                        subprocess.call(["npm", "run", "client"], cwd="./sample-openbanking-client-nodejs")

                await conformance.wait_for_state(module_id, ["FINISHED"])

            plan_results.extend(attempt_plan_results)
            consecutive_module_failures.clear()
            break  # success, exit retry loop

        except UnrecoverableHTTPError as e:
            # 401 etc — retrying won't help, abort immediately so queue_worker exits
            print()
            print(failure('Unrecoverable error: Test {} {} - {}'.format(module_with_variants, module_id, e)))
            raise

        except ServerUnavailableError as e:
            print()
            print(warning('Test {} {} failed to run to completion: {}'.format(module_with_variants, module_id, e)))
            print()
            restart_detections.append({'module': module_with_variants, 'attempt': attempt, 'error': str(e)})
            # Discard any result zips exported by a nested op_plan during this failed attempt. The
            # retry re-runs the op_plan under a new plan id, so leaving the partial export in place
            # would give compare-results.py two zips for the same test unit ("More than one result").
            for r in attempt_plan_results:
                partial = r.get('export_filename')
                if partial and os.path.exists(partial):
                    print('Removing partial result export from failed attempt: {}'.format(partial))
                    os.remove(partial)
            if attempt >= max_attempts:
                module_info['error'] = str(e)
                record_module_did_not_complete(module_with_variants)
                break
            continue

        except Exception as e:
            if isinstance(e, ModuleInterruptedError):
                print()
                print(failure('Test {} {} was interrupted by the suite:'.format(module_with_variants, module_id)))
                await print_interruption_cause(module_id)
            else:
                traceback.print_exc()
                print(failure('Exception: Test {} {} failed to run to completion: {}'.format(module_with_variants, module_id, e)))
                print()
            # Propagate any nested op_plan results even though this module failed. The nested plan
            # ran to completion and its result zip was exported and kept, so its results must be
            # analysed like any other - unlike the ServerUnavailableError path above, there is no
            # retry that would re-run it under a new plan id and double-count it. Without this, an
            # rp-against-op pairing reports the driver plan's results only when the outer client
            # test module happens to reach FINISHED rather than INTERRUPTED, which is a race.
            plan_results.extend(attempt_plan_results)
            module_info['error'] = str(e)
            record_module_did_not_complete(module_with_variants)
            break

    if module_id != '':
        test_time_taken[module_id] = time.time() - test_start_time
        try:
            module_info['info'] = await conformance.get_module_info(module_id)
            module_info['logs'] = await conformance.get_test_log(module_id)
        except Exception as cleanup_exc:
            module_info['error'] = str(cleanup_exc)
            print('Failed to retrieve module info/logs for {}: {}'.format(module_id, cleanup_exc))


# from http://stackoverflow.com/a/26445590/3191896 and https://gist.github.com/Jossef/0ee20314577925b4027f
def color(text, **user_styles):

    styles = {
        # styles
        'reset': '\033[0m',
        'bold': '\033[01m',
        'disabled': '\033[02m',
        'underline': '\033[04m',
        'reverse': '\033[07m',
        'strike_through': '\033[09m',
        'invisible': '\033[08m',
        # text colors
        'fg_black': '\033[30m',
        'fg_red': '\033[31m',
        'fg_green': '\033[32m',
        'fg_orange': '\033[33m',
        'fg_blue': '\033[34m',
        'fg_purple': '\033[35m',
        'fg_cyan': '\033[36m',
        'fg_light_grey': '\033[37m',
        'fg_dark_grey': '\033[90m',
        'fg_light_red': '\033[91m',
        'fg_light_green': '\033[92m',
        'fg_yellow': '\033[93m',
        'fg_light_blue': '\033[94m',
        'fg_pink': '\033[95m',
        'fg_light_cyan': '\033[96m',
        # background colors
        'bg_black': '\033[40m',
        'bg_red': '\033[41m',
        'bg_green': '\033[42m',
        'bg_orange': '\033[43m',
        'bg_blue': '\033[44m',
        'bg_purple': '\033[45m',
        'bg_cyan': '\033[46m',
        'bg_light_grey': '\033[47m'
    }

    color_text = ''
    for style in user_styles:
        try:
            color_text += styles[style]
        except KeyError:
            return 'def color: parameter {} does not exist'.format(style)
    color_text += text
    return '\033[0m{}\033[0m'.format(color_text)


def redbg(text):
    return color(text, bold=True, bg_red=True)

def failure(text):
    return color(text, bold=True, fg_red=True)


def warning(text):
    return color(text, bold=True, fg_orange=True)


def success(text):
    return color(text, fg_green=True)


def expected_warning(text):
    return color(text, fg_pink=True)


def expected_failure(text):
    return color(text, fg_light_cyan=True)


def show_plan_results(plan_result, analyzed_result):
    plan_id = plan_result['plan_id']
    plan_modules = plan_result['plan_modules']
    plan_number = plan_result.get('plan_number', 0)
    test_info = plan_result['test_info']
    test_time_taken = plan_result['test_time_taken']
    overall_time = plan_result['overall_time']
    detail_plan_result = analyzed_result['detail_plan_result']

    incomplete = 0
    successful_conditions = 0
    overall_test_results = list(detail_plan_result['overall_test_results'])

    number_of_failures = 0
    number_of_warnings = 0

    counts_unexpected = detail_plan_result['counts_unexpected']

    for module_index, moduledict in enumerate(plan_modules, 1):
        module_name = get_string_name_for_module_with_variant(moduledict)
        if module_name not in test_info:
            if module_name in ignored_modules:
                continue
            print(failure('Test [{}:{}] {} did not run'.format(plan_number, module_index, module_name)))
            continue
        module_info = test_info[module_name]
        module_id = module_info['id']
        info = module_info.get('info')
        logs = module_info.get('logs')

        if info is None or logs is None:
            error = module_info.get('error', 'missing module info/logs')
            print(failure('Test [{}:{}] {} {} missing module info/logs: {}'.format(
                plan_number, module_index, module_name, module_id, error)))
            incomplete += 1
            continue

        status_coloured = info['status']

        if info['status'] != 'FINISHED' and info['status'] != 'INTERRUPTED':
            status_coloured = redbg(status_coloured)
            incomplete += 1

        test_name = info['testName']
        result = overall_test_results.pop(0)['test_result']

        if module_id in test_time_taken:
            test_time = test_time_taken[module_id]
        else:
            test_time = -1
        if info['result'] == 'PASSED':
            result_coloured = success(info['result'])
        elif info['result'] == 'WARNING':
            result_coloured = warning(info['result'])
        elif info['result'] == 'REVIEW':
            result_coloured = color(info['result'], bold=True, fg_light_blue=True)
        else:
            result_coloured = failure(info['result'])

        counts = result['counts']
        print('Test [{}:{}] {} {} {} - result {}. {:d} log entries - {:d} SUCCESS {:d} FAILURE, {:d} WARNING, {:.1f} seconds'.
              format(plan_number, module_index, module_name, module_id, status_coloured, result_coloured, len(logs),
                     counts['SUCCESS'], counts['FAILURE'], counts['WARNING'], test_time))

        summary_unexpected_failures_test_module(result, test_name, module_id)

        successful_conditions += counts['SUCCESS']
        number_of_failures += counts['FAILURE']
        number_of_warnings += counts['WARNING']

    print(
        '\nOverall totals: ran {:d} test modules. '
        'Conditions: {:d} successes, {:d} failures, {:d} warnings. {:.1f} seconds'.
        format(len(test_info), successful_conditions, number_of_failures, number_of_warnings, overall_time))
    print('\n{}plan-detail.html?plan={}\n'.format(api_url_base, plan_id))

    # one of the entries in the dict is the test_plan_name
    if len(test_info) - 1 != len(plan_modules):
        print(failure("** NOT ALL TESTS FROM PLAN WERE RUN **"))
        return

    if incomplete != 0:
        print(failure("** {:d} TEST MODULES DID NOT RUN TO COMPLETION **".format(incomplete)))
        return

    if counts_unexpected['UNEXPECTED_FAILURES'] > 0:
        print(failure("** SOME TEST MODULES HAVE CONDITION UNEXPECTED FAILURES **"))

    if  counts_unexpected['UNEXPECTED_WARNINGS'] > 0:
        print(failure("** SOME TEST MODULES HAVE CONDITION UNEXPECTED WARNINGS **"))

    if counts_unexpected['UNEXPECTED_SKIPS'] > 0:
        print(failure("** SOME TEST MODULES WERE UNEXPECTEDLY SKIPPED **"))

    if counts_unexpected['EXPECTED_FAILURES_NOT_HAPPEN'] > 0:
        print(failure("** SOME TEST MODULES HAVE CONDITION EXPECTED FAILURE DID NOT HAPPEN **"))

    if counts_unexpected['EXPECTED_WARNINGS_NOT_HAPPEN'] > 0:
        print(failure("** SOME TEST MODULES HAVE CONDITION EXPECTED WARNING DID NOT HAPPEN **"))

    if counts_unexpected['EXPECTED_SKIPS_NOT_HAPPEN'] > 0:
        print(failure("** SOME TEST MODULES WERE EXPECTED TO BE SKIPPED BUT COMPLETED **"))


# Returns object contains 'plan_did_not_complete' and 'detail_plan_result', ie.
# 'plan_did_not_complete' = NOT_COMPLETE
#     some test modules did not run complete
# 'plan_did_not_complete' = FAILURE_OR_WARNING
#     if any test unexpectedly failed to run to completion
#     if any test was expected to be skipped but wasn't
#     if condition failure/warning occurs and isn't listed in the config json file
#     if failure/warning is expected and doesn't occur
# 'plan_did_not_complete' = COMPLETE
#     all test modules run complete
def analyze_plan_results(plan_result, expected_failures_list, expected_skips_list):
    plan_modules = plan_result['plan_modules']
    test_info = plan_result['test_info']

    incomplete = 0
    overall_test_results = []
    have_ignored_modules = False

    counts_unexpected = {
        'EXPECTED_FAILURES': 0,
        'UNEXPECTED_FAILURES': 0,
        'EXPECTED_FAILURES_NOT_HAPPEN': 0,
        'EXPECTED_WARNINGS': 0,
        'UNEXPECTED_WARNINGS': 0,
        'EXPECTED_WARNINGS_NOT_HAPPEN': 0,
        'EXPECTED_SKIPS': 0,
        'UNEXPECTED_SKIPS': 0,
        'EXPECTED_SKIPS_NOT_HAPPEN': 0
    }

    for moduledict in plan_modules:
        module=moduledict['testModule']
        module_name_with_variant = get_string_name_for_module_with_variant(moduledict)
        if module_name_with_variant not in test_info:
            if module in ignored_modules:
                have_ignored_modules = True
                continue
            continue
        module_info = test_info[module_name_with_variant]
        info = module_info.get('info')
        logs = module_info.get('logs')

        if info is None or logs is None:
            incomplete += 1
            continue

        module_id = module_info['id']
        variant = module_info['info']['variant']

        if module in untested_test_modules:
            untested_test_modules.remove(module)

        if info['status'] != 'FINISHED' and info['status'] != 'INTERRUPTED':
            incomplete += 1
        if 'result' not in info or info['result'] is None:
            info['result'] = 'UNKNOWN'

        test_name = info['testName']
        result = analyze_result_logs(module_id, test_name, variant, info['result'], plan_result, logs, expected_failures_list, expected_skips_list, counts_unexpected)

        log_detail_link = '{}log-detail.html?log={}'.format(api_url_base, module_id)
        test_result = {'test_name': test_name, 'variant': variant, 'log_detail_link': log_detail_link, 'test_result': result}
        overall_test_results.append(test_result)

    detail_plan_result = {
        'plan_name': plan_result['test_plan'],
        'plan_config_file': plan_result['config_file'],
        'overall_test_results': overall_test_results,
        'counts_unexpected': counts_unexpected,
        'variant': variant
    }

    if (not have_ignored_modules and (len(test_info) - 1) != len(plan_modules) or incomplete != 0):
        return {'plan_did_not_complete': 'NOT_COMPLETE', 'detail_plan_result': detail_plan_result}
    elif (counts_unexpected['UNEXPECTED_FAILURES']
          or counts_unexpected['UNEXPECTED_WARNINGS']
          or counts_unexpected['UNEXPECTED_SKIPS']
          or counts_unexpected['EXPECTED_FAILURES_NOT_HAPPEN']
          or counts_unexpected['EXPECTED_WARNINGS_NOT_HAPPEN']
          or counts_unexpected['EXPECTED_SKIPS_NOT_HAPPEN']):
        return {'plan_did_not_complete': 'FAILURE_OR_WARNING', 'detail_plan_result': detail_plan_result}
    else:
        return {'plan_did_not_complete': 'COMPLETE', 'detail_plan_result': detail_plan_result}


# Analyze all log of a test module and return object contains:
#   'expected_failures': list all expected failures condition
#   'unexpected_failures': list all unexpected failures condition
#   'expected_failures_did_not_happen': list all expected failures condition did not happen
#   'expected_warnings': list all expected warnings condition
#   'unexpected_warnings': list all unexpected warnings condition
#   'expected_warnings_did_not_happen': list all expected warnings condition did not happen
#   'counts': contains number of success condition, number of warning condition and number of failure condition
def analyze_result_logs(module_id, test_name, variant, test_result, plan_result, logs, expected_failures_list, expected_skips_list, counts_unexpected):
    counts = {'SUCCESS': 0, 'WARNING': 0, 'FAILURE': 0}
    expected_failures = []
    unexpected_failures = []
    expected_failures_did_not_happen = []

    expected_warnings = []
    unexpected_warnings = []
    expected_warnings_did_not_happen = []

    expected_skip = False
    unexpected_skip = False
    expected_skip_did_not_happen = False

    # test_plan = plan_result['test_plan']
    config_filename = plan_result['config_file']

    def is_expected_for_this_test(obj):
        """
        Check if an expected failure/warning read from an 'expected' JSON file matches the current test module

        The match is lose and allows the following:
        - test-name may contain shell-style wildcards (mainly '*')
        - configuration-filename may contain shell-style wildcards (mainly '*')
        - variant may be listed as a "*" to match all variants
        - if variant is an object, only the keys/values listed in JSON will be checked (i.e. the entry will be assumed
        to apply to all unlisted variants)

        :param obj: expected_failure_obj entry from json expected list to test
        :return: True if entry matches the current test module
        """

        expected_test_name = obj['test-name']
        if not fnmatch.fnmatch(test_name, expected_test_name):
            return False
        if not fnmatch.fnmatch(config_filename, obj['configuration-filename']):
            return False
        expected_variant = obj.get('variant', None)
        if expected_variant == "*":
            return True
        for k in expected_variant:
            if not k in variant:
                return False
            if expected_variant[k] != variant[k]:
                return False
        return True

    test_expected_failures = list(filter(is_expected_for_this_test, expected_failures_list))
    test_expected_skips = list(filter(is_expected_for_this_test, expected_skips_list))

    block_names = {}
    block_msg = ''
    for log_entry in logs:
        if ('startBlock' in log_entry and log_entry['startBlock'] == True and log_entry['src'] == '-START-BLOCK-'):
            block_names[log_entry['blockId']] = log_entry['msg']
            continue
        if 'result' not in log_entry:
            continue

        if ('blockId' in log_entry):
            blockId = log_entry['blockId']
            if blockId in block_names:
                block_msg = block_names[blockId]
            else:
                # A new blockId was seen without a block start: this shouldn't happen.
                # We don't have a sensible value for block_msg at this point, so log the error and stop analyzing this test.
                print(failure('Unknown block ID in results: {}'.format(blockId)))
                print('See {}log-detail.html?log={}'.format(api_url_base, module_id))
                # Not the whole entry: its other fields can hold keys from the test configuration
                print('Log entry: src={} msg={}'.format(log_entry.get('src'), log_entry.get('msg')))
                break
        else:
            block_msg = ''

        log_result = log_entry['result']  # contains WARNING/FAILURE/INFO/etc
        if log_result in counts:
            counts[log_result] += 1
            log_entry_exist_in_expected_list = False
            for expected_failure_obj in test_expected_failures:
                expected_condition = expected_failure_obj['condition']
                expected_block = expected_failure_obj['current-block']
                expected_result = expected_failure_obj['expected-result']

                if ((expected_block == block_msg or expected_block == '*')
                    and expected_condition == log_entry['src']):

                    # check and list all expected failure
                    if (log_result == 'FAILURE' and expected_result == 'failure'):
                        expected_failures.append({'current_block': block_msg, 'src': log_entry['src']})
                        counts_unexpected['EXPECTED_FAILURES'] += 1

                    # check and list all expected warning
                    elif (log_result == 'WARNING' and expected_result == 'warning'):
                        expected_warnings.append({'current_block': block_msg, 'src': log_entry['src']})
                        counts_unexpected['EXPECTED_WARNINGS'] += 1

                    # this wasn't an expected failure after all
                    else:
                        continue

                    log_entry_exist_in_expected_list = True
                    expected_failure_obj['__used'] = True
                    break

            # list all the unexpected failures/warnings of a test module
            if log_entry_exist_in_expected_list == False:
                if log_result == 'FAILURE':
                    unexpected_failures.append({'current_block': block_msg, 'src': log_entry['src']})
                    counts_unexpected['UNEXPECTED_FAILURES'] += 1

                if log_result == 'WARNING':
                    unexpected_warnings.append({'current_block': block_msg, 'src': log_entry['src']})
                    counts_unexpected['UNEXPECTED_WARNINGS'] += 1

    # list all the expected failures/warnings did not happen for a test module
    for expected_failure_obj in test_expected_failures:
        if '__used' in expected_failure_obj:
            continue
        expected_result = expected_failure_obj['expected-result']
        expected_block = expected_failure_obj['current-block']
        expected_condition = expected_failure_obj['condition']

        if expected_result == 'failure':
            expected_failures_did_not_happen.append({'current_block': expected_block, 'src': expected_condition})
            counts_unexpected['EXPECTED_FAILURES_NOT_HAPPEN'] += 1

        elif expected_result == 'warning':
            expected_warnings_did_not_happen.append({'current_block': expected_block, 'src': expected_condition})
            counts_unexpected['EXPECTED_WARNINGS_NOT_HAPPEN'] += 1

    for expected_skip_obj in test_expected_skips:
        if test_result == 'SKIPPED' or test_result == 'FAILED':
            expected_skip = True
            expected_skip_obj['__used'] = True
        else:
            expected_skip_did_not_happen = True
            counts_unexpected['EXPECTED_SKIPS_NOT_HAPPEN'] += 1

    if test_result == 'SKIPPED' and not expected_skip:
        unexpected_skip = True
        counts_unexpected['UNEXPECTED_SKIPS'] += 1

    # currently the ob intent id match fails for authlete and we don't list it as a 'skip', so we can't check this
    # this shouldn't matter much as all failed test results should have a 'FAILURE' log entry.
    #if test_result == 'FAILED' and not expected_skip:
    #    print(failure("Test result is FAILED: "+module_id))
    #    counts_unexpected['UNEXPECTED_FAILURES'] += 1

    if test_result != 'PASSED' and \
        test_result != 'WARNING' and \
        test_result != 'REVIEW' and \
        test_result != 'SKIPPED' and \
        test_result != 'FAILED':
        print(failure("Test result is an unexpected value, "+test_result+" for: "+module_id))
        counts_unexpected['UNEXPECTED_FAILURES'] += 1

    return {
        'expected_failures': expected_failures,
        'unexpected_failures': unexpected_failures,
        'expected_failures_did_not_happen': expected_failures_did_not_happen,
        'expected_warnings': expected_warnings,
        'unexpected_warnings': unexpected_warnings,
        'expected_warnings_did_not_happen': expected_warnings_did_not_happen,
        'expected_skip': expected_skip,
        'unexpected_skip': unexpected_skip,
        'expected_skip_did_not_happen': expected_skip_did_not_happen,
        'counts': counts
    }


# Output all unexpected failure for each test module
def summary_unexpected_failures_test_module(result, test_name, module_id):
    expected_failures = result['expected_failures']
    unexpected_failures = result['unexpected_failures']
    expected_failures_did_not_happen = result['expected_failures_did_not_happen']

    expected_warnings = result['expected_warnings']
    unexpected_warnings = result['unexpected_warnings']
    expected_warnings_did_not_happen = result['expected_warnings_did_not_happen']

    expected_skip = result['expected_skip']
    unexpected_skip = result['unexpected_skip']
    expected_skip_did_not_happen = result['expected_skip_did_not_happen']

    if len(expected_failures) > 0:
        print(expected_failure("Expected failure: "))
        print_failure_warning(expected_failures, 'failure', '\t', expected=True)

    if len(unexpected_failures) > 0:
        print(failure("Unexpected failure: "))
        print_failure_warning(unexpected_failures, 'failure', '\t')

    if len(expected_failures_did_not_happen) > 0:
        print(failure("Expected failure did not happen: "))
        print_failure_warning(expected_failures_did_not_happen, 'failure', '\t')

    if len(expected_warnings) > 0:
        print(expected_warning("Expected warning: "))
        print_failure_warning(expected_warnings, 'warning', '\t', expected=True)

    if len(unexpected_warnings) > 0:
        print(warning("Unexpected warning: "))
        print_failure_warning(unexpected_warnings, 'warning', '\t')

    if len(expected_warnings_did_not_happen) > 0:
        print(warning("Expected warning did not happen: "))
        print_failure_warning(expected_warnings_did_not_happen, 'warning', '\t')

    if expected_skip:
        print(expected_warning("Test was skipped as expected"))

    if unexpected_skip:
        print(warning("Test was unexpectedly skipped"))

    if expected_skip_did_not_happen:
        print(warning("Test completed but was expected to be skipped"))


# Output all unexpected failures for all test plan at the end of run-test-plan.py file
def summary_unexpected_failures_all_test_plan(detail_plan_results):
    for detail_plan_result in detail_plan_results:
        if detail_plan_result:
            config_filename = detail_plan_result['plan_config_file']
            test_plan = detail_plan_result['plan_name']
            print(failure('{} - {}: '.format(test_plan, config_filename)))
            overall_test_results = detail_plan_result['overall_test_results']
            counts_unexpected = detail_plan_result['counts_unexpected']
            test_plan_obj = test_plan
            variant = detail_plan_result['variant']

            if counts_unexpected['UNEXPECTED_FAILURES'] > 0:
                print(failure('\tUnexpected failure: '))
                output_summary_test_plan_by_unexpected_type(variant, config_filename, overall_test_results, 'unexpected_failures', 'failure')

            if counts_unexpected['EXPECTED_FAILURES_NOT_HAPPEN'] > 0:
                print(failure('\tExpected failure did not happen: '))
                output_summary_test_plan_by_unexpected_type(variant, config_filename, overall_test_results, 'expected_failures_did_not_happen', 'failure')

            if counts_unexpected['UNEXPECTED_WARNINGS'] > 0:
                print(warning('\tUnexpected warning: '))
                output_summary_test_plan_by_unexpected_type(variant, config_filename, overall_test_results, 'unexpected_warnings', 'warning')

            if counts_unexpected['EXPECTED_WARNINGS_NOT_HAPPEN'] > 0:
                print(warning('\tExpected warning did not happen: '))
                output_summary_test_plan_by_unexpected_type(variant, config_filename, overall_test_results, 'expected_warnings_did_not_happen', 'warning')
            if counts_unexpected['UNEXPECTED_SKIPS'] > 0:
                print(warning('\tUnexpected skip: '))
                output_summary_test_plan_by_unexpected_type(variant, config_filename, overall_test_results, 'unexpected_skip', 'warning')
            if counts_unexpected['EXPECTED_SKIPS_NOT_HAPPEN'] > 0:
                print(warning('\tExpected skip did not happen: '))
                output_summary_test_plan_by_unexpected_type(variant, config_filename, overall_test_results, 'expected_skip_did_not_happen', 'warning')


def output_summary_test_plan_by_unexpected_type(variant, config_filename, overall_test_results, key, unexpected_type):
    for test_result in overall_test_results:
        result = test_result['test_result']
        if result[key]:
            test_name = test_result['test_name']
            fullvariant = test_result['variant']
            header = '\t\t{} {}'.format(test_name, test_result['log_detail_link'])
            if 'skip' in key:
                print(failure(header))
                continue
            if unexpected_type == 'failure':
                print(failure(header))
            else:
                print(warning(header))
            print_template = 'unexpected' in key
            print_failure_warning(result[key], unexpected_type, '\t\t\t', variant=fullvariant, config=config_filename, test=test_name, print_template=print_template)


def print_failure_warning(failure_warning_list, status, tab_format, variant=None, expected=False, config=None, test=None, print_template=False):
    for failure_warning in failure_warning_list:
        msg = "{}Block name: '{}' - Condition: '{}'".format(tab_format,
                                                            failure_warning['current_block'],
                                                            failure_warning['src'])
        template = {
            'test-name': test,
            'variant': variant,
            'configuration-filename': config,
            'current-block': failure_warning['current_block'],
            'condition': failure_warning['src'],
            'expected-result': status,
            'comment': '**CHANGE ME** explain why this failure occurs'
        }
        if (status == 'failure'):
            if expected:
                print(expected_failure(msg))
            else:
                print(failure(msg))
                if print_template:
                    start_section("template_expected_failure", "Template expected failure json:", True)
                    # print json, skipping timestamp addition for easy C&P
                    print(json.dumps(template, indent=4)+",\n", file=sys.__stdout__)
                    end_section("template_expected_failure")
        else:
            if expected:
                print(expected_warning(msg))
            else:
                print(warning(msg))
                if print_template:
                    start_section("template_expected_warning", "Template expected warning json:", True)
                    # print json, skipping timestamp addition for easy C&P
                    print(json.dumps(template, indent=4)+",\n", file=sys.__stdout__)
                    end_section("template_expected_warning")


def load_expected_problems(filespec):
    # read json config file which records a list of expected failures/warnings
    all_loaded = []
    for fname in filespec.split("|"):
        with open(fname) as f:
            data = f.read();
            if data:
                all_loaded.extend(json.loads(data))

    # Check for duplicates
    seen = []
    duplicates = []
    filtered = []
    for item in all_loaded:
        key = tuple(item.get(field, None) for field in ['test-name', 'variant', 'configuration-filename', 'condition', 'current-block'])
        if key in seen:
            duplicates.append(item)
        else:
            seen.append(key)
            filtered.append(item)

    if duplicates:
        print(warning("** Some entries in the json is duplicated **"))
        for entry in duplicates:
            entry_duplicate_json = {
                'test-name': entry['test-name'],
                'variant': entry.get('variant', None),
                'configuration-filename': entry['configuration-filename'],
                'current-block': entry['current-block'],
                'condition': entry['condition'],
                'expected-result': entry['expected-result']
            }
            print(json.dumps(entry_duplicate_json, indent=4) + "\n", file=sys.__stdout__)

    return filtered


def parser_args_cli():
    # Parser arguments list which is supplied by the user
    parser = argparse.ArgumentParser(description='Parser arguments list which is supplied by the user')

    parser.add_argument('--export-dir', help='Directory to save exported results into', default=None)
    parser.add_argument('--no-parallel', help='Disable parallel running of tests', action='store_true')
    parser.add_argument('--no-parallel-for-no-alias', help='Disable parallel running of tests with no alias', action='store_true')
    parser.add_argument('--show-untested-test-modules', help='Flag to require show or do not show test modules which were untested', default='')
    parser.add_argument('--verbose', help='Print out details of unexpected failures/warnings including a template for the expected failures file, and print details of expected failures/warnings that do not happen', action='store_true')
    parser.add_argument('--expected-failures-file', help='Json configuration file name which records a list of expected failures/warnings', default='')
    parser.add_argument('--expected-skips-file', help='Json configuration file name which records a list of expected skipped tests', default='')
    parser.add_argument('--rerun', help='Rerun specific test plans/modules by ID, e.g. 2 or 2:6 or 1,3 (requires same suite option)', default=None)
    parser.add_argument('--list', help='Show numbered plan list without running tests', action='store_true')
    parser.add_argument('params', nargs='+', help='List parameters contains test-plan-name and configuration-file to run all test plan. Syntax: <test-plan-name> <configuration-file> ...')

    return parser.parse_args()


def secondssince1970():
    return int(time.mktime(datetime.datetime.now().timetuple()))


def start_section(name, heading, collapsed=False):
    if "CI" not in os.environ:
        return
    sys.stdout.flush()
    sys.stderr.flush()
    # documentation: https://docs.gitlab.com/ci/jobs/job_logs/#custom-collapsible-sections
    if collapsed:
        name += "[collapsed=true]"
    print("\x1b[0Ksection_start:{}:{}\r\x1b[0K{}".format(secondssince1970(), name, heading), file=sys.__stdout__)


def end_section(name):
    if "CI" not in os.environ:
        return
    print("\x1b[0Ksection_end:{}:{}\r\x1b[0K".format(secondssince1970(), name,), file=sys.__stdout__)
    sys.stdout.flush()
    sys.stderr.flush()

def parse_rerun_arg(rerun_str):
    """Parse --rerun argument into plan_numbers set and module_filters dict.

    Returns (plan_numbers, module_filters) where:
    - plan_numbers: set of plan numbers to run (e.g. {1, 3})
    - module_filters: dict of plan_number -> set of module numbers (e.g. {2: {6}})
    """
    plan_numbers = set()
    module_filters = {}
    for item in rerun_str.split(','):
        item = item.strip()
        if ':' in item:
            plan_str, mod_str = item.split(':', 1)
            plan_num = int(plan_str)
            mod_num = int(mod_str)
            plan_numbers.add(plan_num)
            if plan_num not in module_filters:
                module_filters[plan_num] = set()
            module_filters[plan_num].add(mod_num)
        else:
            plan_numbers.add(int(item))
    return plan_numbers, module_filters

# Global: module filters from --rerun, keyed by plan number
rerun_module_filters = {}

async def run_test_plan_wrapper(plan_name, config_json, export_dir, client_certs):
    test_plan_obj = plan_name
    result = await run_test_plan(test_plan_obj, config_json, export_dir, client_certs)
    if isinstance(result, list):
        results.extend(result)
    else:
        results.append(result)


async def main():
    global conformance
    global api_url_base
    global untested_test_modules
    global args

    dev_mode = 'CONFORMANCE_DEV_MODE' in os.environ

    if 'CONFORMANCE_SERVER' in os.environ:
        api_url_base = os.environ['CONFORMANCE_SERVER']
        if api_url_base == "":
            print("Error: run-test-plan.py: CONFORMANCE_SERVER in environment seems to be empty")
            sys.exit(1)
        if not api_url_base.endswith('/'):
            # make sure it ends in a / as the client tests assume that
            api_url_base += '/'
            os.environ['CONFORMANCE_SERVER'] = api_url_base

        if 'CONFORMANCE_SERVER_MTLS' in os.environ:
            mtls_url_base = os.environ['CONFORMANCE_SERVER_MTLS']
            if mtls_url_base == "":
                mtls_url_base = api_url_base
            if not mtls_url_base.endswith('/'):
                # make sure it ends in a / as the client tests assume that
                mtls_url_base += '/'
        else:
            mtls_url_base = api_url_base
        os.environ['CONFORMANCE_SERVER_MTLS'] = mtls_url_base
    else:
        # local development settings
        ngrok_url = None
        try:
            req = urllib.request.Request('http://localhost:4040/api/tunnels')
            with urllib.request.urlopen(req, timeout=2) as resp:
                tunnels = json.loads(resp.read())
                public_url = tunnels.get('tunnels', [{}])[0].get('public_url')
                if public_url:
                    ngrok_url = public_url
                    print("Detected ngrok tunnel: " + ngrok_url)
        except Exception:
            pass

        if ngrok_url:
            api_url_base = ngrok_url
            if not api_url_base.endswith('/'):
                api_url_base += '/'
            print("Using ngrok URL as CONFORMANCE_SERVER: " + api_url_base)
        else:
            api_url_base = 'https://localhost.emobix.co.uk:8443/'
            print("CONFORMANCE_SERVER environment variable not set, defaulting to " + api_url_base)

        dev_mode = True

        os.environ["CONFORMANCE_SERVER"] = api_url_base
        os.environ["CONFORMANCE_SERVER_MTLS"] = 'https://localhost.emobix.co.uk:8444/'
        # {LOCALBASEURL} always resolves to the server's internal base URL.
        # Modules that don't override baseUrl with externalUrlOverride (FAPI1, FAPI2,
        # CIBA) generate redirect_uri from fintechlabs.base_url (localhost), so their
        # OP-against-RP configs must use {LOCALBASEURL} to match.
        os.environ["CONFORMANCE_SERVER_LOCAL"] = 'https://localhost.emobix.co.uk:8443/'

    client_certs = {}
    key_directory = os.path.dirname(os.path.abspath(__file__)) + '/certs-keys/'
    key_files = os.listdir(key_directory )

    for a_file in key_files:
        print('Loading '+ a_file)
        with open(key_directory + a_file) as f:
            cnt = f.read()
            client_certs[a_file] = cnt.replace("\n", " ")

    # Certificates and keys that must not be public live in the private repository, checked out
    # next to this one, and are referenced from configs as {filename} in the same way.
    private_key_directory = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..', 'conformance-suite-private', 'certs-keys')
    if os.path.isdir(private_key_directory):
        for a_file in sorted(os.listdir(private_key_directory)):
            a_path = os.path.join(private_key_directory, a_file)
            if not os.path.isfile(a_path):
                continue
            try:
                with open(a_path) as f:
                    cnt = f.read().strip()
            except UnicodeDecodeError:
                # a binary file (DER, PKCS#12) cannot be substituted into a JSON config
                print('Skipping private ' + a_file + ' (not text)')
                continue
            print('Loading private ' + a_file)
            if cnt.startswith('-----BEGIN'):
                # mtls.cert and mtls.key need the PEM line structure, so keep newlines as JSON escapes
                client_certs[a_file] = cnt.replace("\n", "\\n")
            else:
                client_certs[a_file] = cnt.replace("\n", " ")

    if dev_mode:
        token = None
    else:
        token = os.environ['CONFORMANCE_TOKEN']

    args = parser_args_cli()
    show_untested = args.show_untested_test_modules
    verbose = args.verbose
    params = args.params


    to_run = []

    cmd_line = ' '.join(params)
    for tokens, start, end  in test_plan.scan_string(cmd_line):
        test = cmd_line[start:end]
        a_test = tokens[0]
        a_test["src"] = test
        to_run.append((a_test, a_test["test"]["config_file"]))

    # Assign plan numbers
    for i, (plan_obj, config) in enumerate(to_run, 1):
        plan_obj["plan_number"] = i

    # --list: print numbered plans and exit without connecting to the server
    if args.list:
        for plan_obj, config in to_run:
            test = plan_obj["test"]
            modules = test.get("modules", [])
            module_str = ",".join(modules) if modules else test["test_name"]
            configs = os.path.basename(config)
            op_test = plan_obj.get("op_test")
            if op_test:
                op_config = op_test.get("config_file")
                if op_config and os.path.basename(op_config) != configs:
                    configs += " / " + os.path.basename(op_config)
                op_modules = op_test.get("modules", [])
                op_str = ",".join(op_modules) if op_modules else op_test["test_name"]
                print("{:3d}. {} {{{}}} [{}]".format(plan_obj["plan_number"], module_str, op_str, configs))
            else:
                print("{:3d}. {} [{}]".format(plan_obj["plan_number"], module_str, configs))
        sys.exit(0)

    # Parse --rerun filter
    global rerun_module_filters
    rerun_plan_numbers = None
    if args.rerun:
        rerun_plan_numbers, rerun_module_filters = parse_rerun_arg(args.rerun)
        max_plan = len(to_run)
        for pn in rerun_plan_numbers:
            if pn < 1 or pn > max_plan:
                print("Error: --rerun plan number {} is out of range (1-{})".format(pn, max_plan))
                sys.exit(1)
        to_run = [(plan_obj, config) for plan_obj, config in to_run if plan_obj["plan_number"] in rerun_plan_numbers]
        print("Rerunning {} plan(s): {}\n".format(len(to_run), args.rerun))

    verify_ssl = not dev_mode and not 'DISABLE_SSL_VERIFY' in os.environ
    conformance = Conformance(api_url_base, token, verify_ssl)

    try:
        await conformance.wait_for_server_ready()
    except ServerUnavailableError:
        raise Exception("failed to connect to conformance suite")
    all_test_modules_array = await conformance.get_all_test_modules()

    # convert the array into a dictionary with the testName as the key
    all_test_modules = {m['testName']: m for m in all_test_modules_array}
    untested_test_modules = sorted(all_test_modules.keys())

    expected_failures_list = []
    if args.expected_failures_file:
        expected_failures_list = load_expected_problems(args.expected_failures_file)
        print('Loaded {} expected failures from {}'.format(len(expected_failures_list), args.expected_failures_file))
    else:
        print('No expected failures file specified')

    expected_skips_list = []
    if args.expected_skips_file:
        expected_skips_list = load_expected_problems(args.expected_skips_file)

    global results
    results = []
    queues = {} # key is alias for test plan, or None
    workers = []
    for (plan_name, config_json) in to_run:
        with open(config_json) as f:
            json_config = f.read()
        # Apply placeholder substitutions before parsing, so configs using
        # {vp-signing-jwk.json} etc. produce valid JSON
        json_config = substitute_key_placeholders(json_config, client_certs, config_json)
        parsed_config = json.loads(json_config)
        if args.no_parallel:
            # put all jobs into same queue
            alias = None
        else:
            alias = parsed_config["alias"] if "alias" in parsed_config else None
        if alias == "oidf-fapi-rp-test":
            # the RP against OP tests use the sandbox directory and hence the OP tests use this alias and hence need
            # to go into the same queue as the other tests that need this alias
            alias = "oidf-obbsb"
        if alias not in queues:
            queues[alias] = asyncio.Queue()
            parallel_jobs = 2 if alias == None and not args.no_parallel and not args.no_parallel_for_no_alias else 1
            print("Creating queue for "+str(alias)+" parallel="+str(parallel_jobs))
            workers.extend([asyncio.create_task(queue_worker(queues[alias])) for _ in range(parallel_jobs)])
        print("Adding {} {} to queue {}".format(plan_name, config_json, alias))
        queues[alias].put_nowait(run_test_plan_wrapper(plan_name, config_json, args.export_dir, client_certs))

    for q in queues:
        print("plan: joining "+str(q))
        await queues[q].join()
    print("plan: queues done, cancelling workers")
    for worker in workers:
        worker.cancel()
    print("plan: workers cancelled, gathering")
    await asyncio.gather(*workers, return_exceptions=True)
    print("plan: workers gathered")

    await conformance.close_client()

    print("\n\nScript complete - results:")

    did_not_complete = False
    incomplete_tests = []
    failed_plan_results = []
    for result in results:
        print('\n\nResults for [{}] {} with configuration {}:'.format(result.get('plan_number', 0), result['test_plan'], result['config_file']))
        plan_result = analyze_plan_results(result, expected_failures_list, expected_skips_list)
        show_plan_results(result, plan_result)
        plan_did_not_complete = plan_result['plan_did_not_complete']
        if plan_did_not_complete == 'NOT_COMPLETE':
            did_not_complete = True
            test_info = result['test_info']
            for module_name, module_info in test_info.items():
                if module_name == 'test_plan_name':
                    continue
                error = module_info.get('error')
                info = module_info.get('info')
                if error and not info:
                    # Module never got created (e.g. plan creation failed)
                    incomplete_tests.append({
                        'test_name': module_name,
                        'id': '',
                        'status': 'ERROR',
                        'error': error
                    })
                elif info and info['status'] != 'FINISHED' and info['status'] != 'INTERRUPTED':
                    module_id = module_info['id']
                    log_detail_link = '{}log-detail.html?log={}'.format(api_url_base, module_id)
                    incomplete_tests.append({
                        'test_name': info['testName'],
                        'id': module_id,
                        'status': info['status'],
                        'log_detail_link': log_detail_link
                    })
        elif plan_did_not_complete == 'FAILURE_OR_WARNING':
            failed_plan_results.append(plan_result['detail_plan_result'])

    if restart_detections:
        print(warning("\n** Possible server restart(s) detected during test run ({} occurrence(s)) **".format(len(restart_detections))))
        for rd in restart_detections:
            print("  Module: {} (attempt {})".format(rd['module'], rd['attempt']))

    if did_not_complete:
        print(failure("** Exiting with failure - some tests did not run to completion **"))
        if incomplete_tests:
            print("Incomplete test modules:")
            for t in incomplete_tests:
                if 'error' in t:
                    print('  {} (status: {})'.format(t['test_name'], t['status']))
                    print('    Error: {}'.format(t['error']))
                else:
                    print('  {} {} (status: {})'.format(t['test_name'], t['id'], t['status']))
                    print('    {}'.format(t['log_detail_link']))
        sys.exit(1)

    failed = False

    # analyze_plan_results will remove expected failures and skips from the list, so if
    # any remain at this point, they are unused and should be warned about.
    def is_unused(obj):
        return not '__used' in obj

    unused_expected_failures = list(filter(is_unused, expected_failures_list))
    if unused_expected_failures and not args.rerun:
        print(failure("** Exiting with failure - some expected failures were not found in any test module of the system **"))
        if verbose:
            start_section("unused_expected_failures", "unused expected failures detail", True)
            for entry in unused_expected_failures:
                entry_invalid_json = {
                    'test-name': entry['test-name'],
                    'variant': entry.get('variant', None),
                    'configuration-filename': entry['configuration-filename'],
                    'current-block': entry['current-block'],
                    'condition': entry['condition'],
                    'expected-result': entry['expected-result']
                }
                print(json.dumps(entry_invalid_json, indent=4) + "\n", file=sys.__stdout__)
            end_section("unused_expected_failures")
        else:
            print("Rerun with --verbose to see details");
        failed = True

    unused_expected_skips = list(filter(is_unused, expected_skips_list))
    if unused_expected_skips and not args.rerun:
        print(failure("** Exiting with failure - some expected skips were not found in any test module of the system **"))
        if verbose:
            start_section("unused_expected_skips", "unused expected skips detail", True)
            for entry in unused_expected_skips:
                entry_invalid_json = {
                    'test-name': entry['test-name'],
                    'variant': entry.get('variant', None),
                    'configuration-filename': entry['configuration-filename']
                }
                print(json.dumps(entry_invalid_json, indent=4) + "\n", file=sys.__stdout__)
            end_section("unused_expected_skips")
        else:
            print("Rerun with --verbose to see details");
        failed = True

    if failed_plan_results:
        if verbose:
            summary_unexpected_failures_all_test_plan(failed_plan_results)
            print(failure("** Exiting with failure - some test modules have unexpected condition failures/warnings **"))
        else:
            print(failure("** Exiting with failure - some test modules have unexpected condition failures/warnings - rerun with --verbose to see details **"))
        failed = True

    # filter untested list, as we don't currently have test environments for these
    for m in untested_test_modules[:]:
        if m in ignored_modules:
            untested_test_modules.remove(m)
            continue

        if all_test_modules[m]['profile'] in ['FAPI1-Advanced-Final-Br-v1']:
            # skip CI brazil v1 as it's deprecated and due to be remoeved 31 Dec 2023
            untested_test_modules.remove(m)
            continue

        if all_test_modules[m]['profile'] in ['FAPI-RW-ID2']:
            # skip CI for FAPI ID2 as we don't have access to a server supporting ID2
            untested_test_modules.remove(m)
            continue

        if re.match(r'(oidcc-session-management-.*)', m):
            # The browser automation currently doesn't seem to work for the iframes/js these tests use
            untested_test_modules.remove(m)
            continue

        if m in ["oidcc-client-test-request-uri-signed-none", "oidcc-client-test-request-uri-signed-rs256"]:
            # It seems these are not currently tested by the CI; see:
            # https://gitlab.com/openid/conformance-suite/-/issues/840
            untested_test_modules.remove(m)
            continue

        #we don't have automated tests for OIDCC RP login/logout tests
        if re.match(r'(oidcc-client-test-.*logout.*)',m) or m == 'oidcc-client-test-session-management':
            untested_test_modules.remove(m)
            continue

        # We have automated OID4VCI issuer tests, but not comprehensive
        # automated OID4VCI wallet tests, so exclude wallet modules here.
        if re.match(r'oid4vci-.*-wallet-', m):
            untested_test_modules.remove(m)
            continue

        # For CIBA RP tests, we will test the main happy path fapi-ciba-id1-client-test,
        # as well as the following modules:
        ciba_additional_rp_modules_promoted_to_ci = {
            "fapi-ciba-id1-client-no-scope-in-token-endpoint-response-test",
            "fapi-ciba-id1-client-respects-interval-test",
            "fapi-ciba-id1-client-slow-down-test",
            "fapi-ciba-id1-client-valid-aud-as-array-test"
        }
        # This first regex does not match "fapi-ciba-id1-client-test", so it's still included
        if re.match(r'fapi-ciba-id1-client-.+-test',m) and m not in ciba_additional_rp_modules_promoted_to_ci:
            untested_test_modules.remove(m)
            continue

        if re.match(r'fapi2-security-profile-final-grant-management-', m):
            # There is still no reference implementation for the grant management spec implemented
            untested_test_modules.remove(m)
            continue

        client_test = re.match(r'fapi-rw-id2-client-.*', m) or \
                      re.match(r'fapi1-advanced-final-client-.*', m) or \
                      re.match(r'fapi2-security-profile-id2-client-.*', m) or \
                      re.match(r'fapi2-security-profile-final-client-.*', m) or \
                      re.match(r'oidcc-client-.*', m)
        ciba_op_test = re.match(r'fapi-ciba-id1.*', m)
        rp_initiated_logout = re.match(r'oidcc-.*-logout.*', m)
        ekyc_test = re.match(r'ekyc-server-', m)
        authzen_test = re.match(r'authzen-pdp-', m)
        federation_test = re.match(r'openid-federation-', m)
        ssf_test = all_test_modules[m]['profile'] in ['OIDSSF']
        fapi1r = all_test_modules[m]['profile'] in ['FAPI-R']
        fapi1 = all_test_modules[m]['profile'] in ['FAPI1-Advanced-Final']
        oidcc = all_test_modules[m]['profile'] in ['OIDCC']
        fapi2 = all_test_modules[m]['profile'] in ['FAPI2-Security-Profile-ID2']or all_test_modules[m]['profile'] in ['FAPI2-Security-Profile-Final']
        fapi2id2 = all_test_modules[m]['profile'] in ['FAPI2-Security-Profile-ID2']
        oid4vp = all_test_modules[m]['profile'] in ['OID4VP-ID2', 'OID4VP-ID3', 'OID4VP-1FINAL']
        oid4vci = all_test_modules[m]['profile'] in ['OID4VCI-1_0']
        brazildcr = re.match(r'.*brazil.*dcr.*', m)
        obuk = re.match(r'.*ensure-server-handles-non-matching-intent-id.*', m) or \
          re.match(r'.*test-essential-acr-sca-claim.*', m)

        if show_untested == 'client':
            # Only run client test, therefore ignore all server test
            if not client_test:
                untested_test_modules.remove(m)
                continue

            if fapi1 or fapi2:
                # no tests for FAPI1-Final / FAPI2 yet
                untested_test_modules.remove(m)
                continue
        elif show_untested == 'server-oidc-provider':
            # Only run server test, ignore all client/CIBA test, plus we don't run the FAPI tests against oidc provider
            if fapi1r or fapi1 or fapi2 or ciba_op_test or client_test or ekyc_test or authzen_test or oid4vp or oid4vci or federation_test or ssf_test:
                untested_test_modules.remove(m)
                continue
        elif show_untested == 'oidcc':
            if not oidcc:
                untested_test_modules.remove(m)
                continue
            # ignore client/CIBA/logout/ekyc/authzen/federation/ssf tests (separate jobs)
            if client_test or ciba_op_test or rp_initiated_logout or ekyc_test or authzen_test or federation_test or ssf_test:
                untested_test_modules.remove(m)
                continue
        elif show_untested == 'fapi-authlete':
            # ignore client/CIBA/logout/ekyc/authzen/federation tests (separate jobs)
            # ignore oidcc (separate oidcc_test job) and vp (separate vc_test job)
            # we've not yet setup fapi2 brazil dcr or uk test runs
            if client_test or ciba_op_test or rp_initiated_logout or ekyc_test or authzen_test or federation_test or ssf_test or fapi2id2 or (fapi2 and (brazildcr or obuk)) or oid4vp or oid4vci or oidcc:
                untested_test_modules.remove(m)
                continue
            # The KSA-specific FAPI2 OP modules have no server to run against in CI. Unlike
            # connectid_au and cbuae, there is no Authlete config for the FAPI2 KSA profile
            # (only FAPI1, authlete-fapi1-final-mtls-sama.json), so no full
            # fapi2-message-signing-final-test-plan[fapi_profile=ksa] run exists - the only KSA
            # FAPI2 coverage is the RP-against-OP pairings, which pin a single positive driver
            # module. These modules cannot simply be added to a pairing: they are negative tests
            # that expect an 'invalid_request_object' error, but our emulated OP surfaces the
            # ConditionError text as the 'error' value instead, so EnsurePARInvalidRequestObjectError
            # would fail. Covering them for real needs the OP to raise a proper OAuth error.
            if re.match(r'fapi2-security-profile-final-ksa-', m):
                untested_test_modules.remove(m)
                continue
            # we run the AU-CDR happy path op-against-rp, but not the CDR-specific negative/amendment modules
            if re.match(r'fapi2-security-profile-final-cdr-', m):
                untested_test_modules.remove(m)
                continue
        elif show_untested == 'server-panva':
            if ekyc_test or authzen_test or ciba_op_test or fapi1r or client_test or brazildcr or fapi1 or fapi2 or oidcc or oid4vp or oid4vci or federation_test or ssf_test:
                untested_test_modules.remove(m)
                continue
        elif show_untested == 'ekyc':
            if not ekyc_test:
                untested_test_modules.remove(m)
                continue
        elif show_untested == 'authzen':
            if not authzen_test:
                untested_test_modules.remove(m)
                continue
        elif show_untested == 'federation':
            if(
                not federation_test
                or re.match(r'openid-federation-client', m)
                or re.match(r'openid-federation-automatic-client-registration-expect-entity-configuration-request', m)
                or re.match(r'openid-federation-automatic-client-registration-invalid', m)
                or re.match(r'openid-federation-automatic-client-registration-with-.*-trust-chain', m)
                or re.match(r'openid-federation-list-and-fetch', m)
            ):
                untested_test_modules.remove(m)
                continue
        elif show_untested == 'all-except-logout':
            # we don't run the rp initiated logout tests against Authlete; SSF has its own job
            if rp_initiated_logout or ssf_test:
                untested_test_modules.remove(m)
                continue
        elif show_untested == 'ssf':
            if not ssf_test:
                untested_test_modules.remove(m)
                continue
            # Suite-vs-suite pairings cannot host these modules, see makeSsfTests in
            # .gitlab-ci/run-tests.sh:
            #  - the emulated transmitter grades an unparsable body as a receiver failure, keeps
            #    one stream per receiver (no second stream, no per-stream poll endpoint_url) and
            #    answers status updates only under the default profile;
            #  - the emulated receiver acknowledges every push, uses the stream it created,
            #    re-authenticates on no 401 and ends its modules right after the verification,
            #    so the receiver modules that need a rejection, an abandoned stream, a token
            #    refresh or a long-lived stream have no counterpart.
            ssf_modules_without_pairing = {
                "openid-ssf-stream-subject-control",
                "openid-ssf-transmitter-poll-endpoint-url-unique-per-stream",
                "openid-ssf-stream-control-error-create-stream-with-broken-input",
                "openid-ssf-stream-control-error-create-stream-with-duplicate-config",
                "openid-ssf-stream-control-error-read-status-of-unknown-stream",
                "openid-ssf-transmitter-stream-verification-error-unknown-stream",
                "openid-ssf-transmitter-stream-verification-error-invalid-body",
                "openid-ssf-stream-control-error-update-stream-with-invalid-token",
                "openid-ssf-stream-control-error-update-stream-with-invalid-body",
                "openid-ssf-stream-control-error-update-unknown-stream",
                "openid-ssf-stream-control-error-replace-stream-with-invalid-body",
                "openid-ssf-stream-control-error-replace-stream-with-invalid-token",
                "openid-ssf-stream-control-error-replace-unknown-stream",
                "openid-ssf-transmitter-paused-stream-holds-events",
                "openid-ssf-transmitter-disabled-stream-drops-events",
                "openid-ssf-receiver-stream-status-update",
                "openid-ssf-receiver-unsolicited-stream-verification",
                "openid-ssf-receiver-stream-supported-events",
                "openid-ssf-receiver-invalid-set-rejection",
                "openid-ssf-receiver-verification-wrong-state",
                "openid-ssf-receiver-verification-wrong-subject",
                "openid-ssf-receiver-redelivered-set",
                "openid-ssf-receiver-removed-subject-event",
                "openid-ssf-receiver-access-token-expiry",
                "openid-ssf-receiver-stream-issuer-mismatch",
                "openid-ssf-receiver-transmitter-initiated-status-change",
            }
            if m in ssf_modules_without_pairing:
                untested_test_modules.remove(m)
                continue
        elif show_untested == 'vc':
            if not oid4vp and not oid4vci:
                untested_test_modules.remove(m)
                continue
            # we only run happy-flow wallet tests, not negative or multisigned tests
            if re.match(r'oid4vp-.*-wallet-negative-test-', m):
                untested_test_modules.remove(m)
                continue
            if re.match(r'oid4vp-.*-wallet-multisigned-', m):
                untested_test_modules.remove(m)
                continue
        elif show_untested == 'ciba':
            # Only run server test, therefore ignore all ciba test
            if not ciba_op_test:
                untested_test_modules.remove(m)
                continue
            ciba_ofbr_op_modules_incompatible_with_rp_ci = {
                "fapi-ciba-id1-ensure-authorization-request-with-invalid-login-hint-fails-for-brazil",
                "fapi-ciba-id1-ensure-authorization-request-with-url-binding-message-warns-for-brazil",
                "fapi-ciba-id1-ensure-authorization-request-with-user-code-fails-for-brazil",
                "fapi-ciba-id1-ensure-requested-expiry-negative-fails-for-brazil",
                "fapi-ciba-id1-ensure-requested-expiry-zero-fails-for-brazil"
            }
            # These modules deliberately send requests that the OFBR RP test correctly rejects,
            # so they cannot be exercised by pairing the OP and RP test suites in CI.
            if m in ciba_ofbr_op_modules_incompatible_with_rp_ci:
                untested_test_modules.remove(m)
                continue
            ciba_connectid_op_modules_promoted_to_ci = {
                "fapi-ciba-id1-connectid-ensure-authorization-request-with-3ds-card-login-hint-succeeds",
                "fapi-ciba-id1-connectid-ensure-authorization-request-with-3ds-payment-authorization-details-succeeds",
                "fapi-ciba-id1-connectid-ensure-authorization-request-with-purpose-succeeds"
            }
            # We do not yet run the ConnectID CIBA-specific negative OP modules in CI.
            if re.match(r'fapi-ciba-id1-connectid-', m) and m not in ciba_connectid_op_modules_promoted_to_ci:
                untested_test_modules.remove(m)
                continue

    if show_untested and len(untested_test_modules) > 0 and not args.rerun:
        print(failure("** Exiting with failure - not all available modules were tested:"))
        for m in untested_test_modules:
            print('{}: {}'.format(all_test_modules[m]['profile'], m))
        failed = True

    if failed and not args.rerun:
        print("\nTo rerun specific plans/modules, use --rerun with the plan number shown above:")
        print("  --rerun 2        # rerun plan [2]")
        print("  --rerun 2:6      # rerun module [2:6]")
        print("  --rerun 1,3      # rerun plans [1] and [3]")

    if failed:
        sys.exit(1)

    print(success("All tests ran to completion. See above for any test condition failures."))
    sys.exit(0)

if __name__ == '__main__':
    asyncio.run(main())
