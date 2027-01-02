{ pkgs, lib, config, inputs, ... }:

let
  pkgs-mongo6 = import inputs.nixpkgs-mongo6 { system = pkgs.stdenv.hostPlatform.system; config = { allowUnfree = true; }; };
  pkgs-nginx = import inputs.nixpkgs-nginx { system = pkgs.stdenv.hostPlatform.system; };
in
{
  env.GREET = "OIDF - Conformance - Local dev env";

  packages = [
    pkgs.git
    pkgs.ngrok
    pkgs.mvnd
    # Used by enterShell to issue the local TLS chain. Previously pulled in
    # implicitly by the `certificates` option, which enterShell now replaces.
    pkgs.mkcert
  ];

  scripts.hello.exec = "echo $GREET";

  enterShell = ''
    hello

    # TLS for the local nginx proxy. This replaces devenv's `certificates` option,
    # which issues a bare leaf certificate: nginx has to serve the full chain
    # (leaf + the mkcert root) so that clients which only have the root out of
    # band can build a path to it. Concatenating the two is the whole reason this
    # is hand-rolled.
    #
    # The trade-off is that devenv's own regeneration and trust-store handling no
    # longer apply: the chain is created once and then left alone. To reissue it
    # (expiry, or a new mkcert root after `mkcert -uninstall`), delete
    # "$MKCERT_DIR" and re-enter the shell.
    MKCERT_DIR="${config.env.DEVENV_STATE}/mkcert/"
    mkdir -p "$MKCERT_DIR"

    if [ ! -f "$MKCERT_DIR/fullchain.pem" ]; then
      echo "creating cert chain"

      mkcert -cert-file "$MKCERT_DIR/cert.pem" -key-file "$MKCERT_DIR/key.pem" "localhost.emobix.co.uk"

      cat "$MKCERT_DIR/cert.pem" "$(mkcert -CAROOT)/rootCA.pem" > "$MKCERT_DIR/fullchain.pem"

      echo "certs created under $MKCERT_DIR"
    fi

    export EXTERNAL_URL=`curl -s localhost:4040/api/tunnels | jq -r ".tunnels[0].public_url"`

    if ! ${pkgs.ngrok}/bin/ngrok config check &>/dev/null; then
      echo "In order to run CIBA ping, Federation, etc tests please make sure to setup a ngrok account"
    fi

  '';

  dotenv.enable = true;

  hosts."localhost.emobix.co.uk" = "127.0.0.1";

  # todo integrate the building, starting conformance and running the CI tests
  enterTest = ''
  '';

  processes = {
    ngrok = {
      exec = "${pkgs.ngrok}/bin/ngrok http https://localhost.emobix.co.uk:8443 --log stdout";
    };
  };

  services.mongodb = {
    enable = true;
    package = pkgs-mongo6.mongodb-6_0;
  };
  # production uses nginx/nginx-ingress:4.0.0 which bundles nginx 1.27.3
  services.nginx = {
    enable = true;
    package = pkgs-nginx.nginxMainline;
        httpConfig = ''
            ssl_protocols       TLSv1.2 TLSv1.3;
            ssl_prefer_server_ciphers on;

            ssl_certificate     ${config.env.DEVENV_STATE}/mkcert/fullchain.pem;
            ssl_certificate_key ${config.env.DEVENV_STATE}/mkcert/key.pem;

            server {
                listen 8443 ssl;
                server_name localhost.emobix.co.uk;
                ssl_verify_client   off;
                client_header_buffer_size 32k;
                large_client_header_buffers 4 32k;

                location / {
                    proxy_pass http://127.0.0.1:8080;
                    proxy_read_timeout 120s;
                    proxy_send_timeout 120s;
                    proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
                    proxy_set_header X-Forwarded-Proto $scheme;
                    proxy_set_header X-Forwarded-Host $host;
                    # Default to 8443 for direct connections; when proxied (e.g. via ngrok),
                    # use the forwarded port or default to 443 (standard HTTPS)
                    set $fwd_port 8443;
                    if ($host != "localhost.emobix.co.uk") {
                        set $fwd_port 443;
                    }
                    proxy_set_header X-Forwarded-Port $fwd_port;
                    proxy_set_header X-Forwarded-Uri $request_uri;
                    proxy_set_header X-Ssl-Cipher $ssl_cipher;
                    proxy_set_header X-Ssl-Protocol $ssl_protocol;
                    proxy_set_header X-Ssl-Cert $ssl_client_cert;
                    proxy_set_header Forwarded 'by=127.0.0.1;for=$remote_addr;host=$host;proto=$scheme';
                    set $mtls_wrong_host "";
                    if ($request_uri ~* "^/test-mtls") {
                        set $mtls_wrong_host "true";
                    }
                    proxy_set_header X-Test-Mtls-Called-On-Wrong-Host $mtls_wrong_host;
                    proxy_pass_request_headers on;
                }
            }
            server {
                listen 8444 ssl;
                server_name localhost.emobix.co.uk;
                ssl_verify_client   optional_no_ca;
                client_header_buffer_size 32k;
                large_client_header_buffers 4 32k;

                location / {
                    proxy_pass http://127.0.0.1:8080;
                    proxy_read_timeout 120s;
                    proxy_send_timeout 120s;
                    proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
                    proxy_set_header X-Forwarded-Proto $scheme;
                    proxy_set_header X-Forwarded-Host $host;
                    proxy_set_header X-Forwarded-Port 8444;
                    proxy_set_header X-Forwarded-Uri $request_uri;
                    proxy_set_header X-Ssl-Cipher $ssl_cipher;
                    proxy_set_header X-Ssl-Protocol $ssl_protocol;
                    proxy_set_header X-Ssl-Cert $ssl_client_cert;
                    proxy_set_header Forwarded 'by=127.0.0.1;for=$remote_addr;host=$host;proto=$scheme';
                    proxy_pass_request_headers on;
                }
            }

            # nginx config with allowed FAPI 2.0 Final SP Ciphers
            # Only used for local development
                server {
                    listen 8445 ssl;
                    server_name localhost;
                    ssl_verify_client optional_no_ca;
                    client_header_buffer_size 32k;
                    large_client_header_buffers 4 32k;

                    # TLS
                    ssl_protocols TLSv1.2 TLSv1.3;
                    ssl_ciphers ECDHE-RSA-AES128-GCM-SHA256:ECDHE-RSA-AES256-GCM-SHA384;
                    ssl_prefer_server_ciphers on;

                    location / {
                        proxy_pass http://127.0.0.1:8080;
                        proxy_read_timeout 120s;
                        proxy_send_timeout 120s;
                        proxy_set_header Host $host;
                        proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
                        proxy_set_header X-Forwarded-Proto $scheme;
                        proxy_set_header X-Forwarded-Host $host;
                        proxy_set_header X-Forwarded-Port 8445;
                        proxy_set_header X-Forwarded-Uri $request_uri;
                        proxy_set_header X-Ssl-Cipher $ssl_cipher;
                        proxy_set_header X-Ssl-Protocol $ssl_protocol;
                        proxy_set_header X-Ssl-Cert $ssl_client_cert;
                        proxy_set_header Forwarded "by=$server_addr;for=$remote_addr;host=$host;proto=$scheme";
                        proxy_pass_request_headers on;
                    }
                }

        '';
  };

  # https://devenv.sh/languages/
  languages.java = {
    enable = true;
    jdk.package = pkgs.jdk21;
    maven.enable = true;
  };

  languages.python = {
    enable = true;
    package = pkgs.python312;
    venv.enable = true;
    venv.requirements = ''
      httpx
      pyparsing>=3
      cryptography
    '';
  };

  languages.javascript = {
    enable = true;
    npm = {
      enable = true;
    };
  };

  git-hooks.hooks.fix-whitespace = {
      enable = true;
      name = "Check Whitespace";
      entry = "python3 scripts/checkwhitespace.py --fix";
      pass_filenames = false;
    };
  git-hooks.hooks.agent-skill-portability = {
      enable = true;
      name = "Agent skill portability";
      entry = "python3 scripts/check_agent_skill_portability.py --index";
      pass_filenames = false;
      always_run = true;
    };
  git-hooks.hooks.mvn-check = {
      enable = true;
      name = "PMD and Checkstyle";
      entry = "mvnd checkstyle:check pmd:check";
      pass_filenames = false;
      types = [ "java" ];
    };
  git-hooks.hooks.prettier = {
      enable = true;
      name = "Prettier";
      entry = "bash -c 'cd frontend && npm run format'";
      pass_filenames = false;
      files = "^(frontend/|src/main/resources/static/components/)";
    };
  # Mirrors the blocking `frontend_lint` CI job (.gitlab/ci/frontend.yml): eslint,
  # vitest unit project, tsc, jsdoc/icon/lit-analyzer linters and codegen:check.
  git-hooks.hooks.frontend-checks = {
      enable = true;
      name = "Frontend checks (npm run test:ci)";
      entry = "bash -c 'cd frontend && npm run test:ci'";
      pass_filenames = false;
      files = "^(frontend/|src/main/resources/(static|templates)/)";
    };

  # See full reference at https://devenv.sh/reference/options/
}
