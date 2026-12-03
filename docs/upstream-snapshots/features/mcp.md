MCP2-0Antigravity AppFeaturesMCP Antigravity App FeaturesAntigravity AppAntigravity CLIIDE ExtensionsAntigravity IDE

Available on:Antigravity AppAntigravity CLIIDE extensionsAntigravity IDE

# Model Context Protocol (MCP)
Section titled “Model Context Protocol (MCP)”

Antigravity supports the Model Context Protocol (MCP), an open standard that lets AI agents and editors securely connect to local developer tools, databases, file parsers, and external remote APIs. This integration provides the AI model with real-time context and execution capabilities beyond your immediate workspace.

In this guide, you’ll learn how to connect and configure MCP servers across Antigravity products.

## What is MCP?
Section titled “What is MCP?”

MCP acts as a universal bridge between Antigravity and your broader development environment. Instead of manually copying and pasting database schemas, logs, or API specifications into prompts or chat panels, MCP lets Antigravity fetch structured context directly or execute safe actions on your behalf when needed.

### Add context
Section titled “Add context”

With MCP, Antigravity can use live data from connected MCP servers to inform its reasoning and suggestions:

- When writing a SQL query, Antigravity can inspect your live Neon, Supabase, or AlloyDB schema to suggest correct table and column names.

- When debugging deployment failures, Antigravity can pull recent build logs directly from Netlify or Heroku.

### Add custom tools
Section titled “Add custom tools”

With MCP, Antigravity can execute specific, safe actions defined by your connected servers:

- Create a Linear issue for a TODO item.

- Search Notion or GitHub for authentication patterns.

### Add interactive UIs (MCP Apps)
Section titled “Add interactive UIs (MCP Apps)”

With MCP Apps, an MCP tool can point to a ui:// HTML resource on the same server so the Antigravity App renders an interactive view inline in chat, in the side panel, full-page from the left sidebar, or as a custom file viewer. Non-UI surfaces such as the Antigravity CLI run the same tools using their plain-text content results.

## Getting started by surface
Section titled “Getting started by surface”

- Antigravity App

- Antigravity CLI

- Antigravity IDE

### Antigravity App
Section titled “Antigravity App”

In the Antigravity App, you can manage your MCP servers in the MCP Servers section of the Customizations page.

To view and update your MCP servers:

- Click Customizations in the sidebar.

- Click Installed and scroll to the MCP Servers section.

To install an MCP server from the MCP Servers section:

- Click Add MCP Server (+). This opens a searchable list of available MCP servers.

- Search or scroll to an MCP server you’d like to install.

- Click Add.

To manage an MCP server, click More actions (⋮) next to it, and then choose Restart, Disable, or Delete. To find your configuration file, click Copy Config File Path in the section header.

### Antigravity CLI
Section titled “Antigravity CLI”

Antigravity CLI supports both local stdio processes and remote host MCP server configurations. The simplest path to installing an MCP server on Antigravity CLI is by using the Interactive MCP Manager. You can also manually edit your global server setup or workspace-level mcp_config.json.

#### Interactive MCP manager
Section titled “Interactive MCP manager”

Type /mcp inside the prompt panel and press Enter to open the interactive MCP Manager Overlay. This panel lets you perform the following actions:

- View live status rings for active, disconnected, or loading servers.

- Manually reload server configurations or inspect real-time connection logs.

#### Global and workspace server configs
Section titled “Global and workspace server configs”

Antigravity CLI loads MCP server definitions from two configuration files:

- Global configuration: ~/.gemini/config/mcp_config.json, which applies to all your projects.

- Workspace configuration: <workspace>/.agents/mcp_config.json, which applies only to that workspace.

Enabled plugins can also add MCP servers (defined in a plugin’s <plugin-root>/mcp_config.json file; see Build plugins).

Edit either file directly using the standard MCP server configuration structure. For example, the following entry connects to a remote server and raises its timeout to 600 seconds (10 minutes) for long-running tools:

{ "mcpServers": { "my-remote-server": { "serverUrl": "https://api.example.com/mcp/", "headers": { "Authorization": "Bearer YOUR_API_TOKEN" }, "timeoutSeconds": 600 } }}

### Antigravity IDE
Section titled “Antigravity IDE”

In Antigravity IDE, the easiest way to manage MCP servers is through the built-in MCP Store. In the MCP Store, you can browse, discover, and install supported MCP servers. You can also install custom servers by updating your mcp_config.json.

To use the MCP Store:

- Click … at the top of the editor’s agent side panel and select MCP Servers.

- Hover over any supported server and click Install (or click a server to view details and then click Install).

- Follow any on-screen prompts.

Once installed, resources and tools from the server are automatically available to the editor.

To connect to a custom MCP server not listed in the store:

- Click … at the top of the editor’s agent side panel and select MCP Servers.

- Click Manage MCP Servers.

- Click View raw config.

- Modify the mcp_config.json file with your custom MCP server configuration.

The configuration file is located globally at ~/.gemini/config/mcp_config.json (or locally in your workspace under .agents/mcp_config.json).

## MCP configuration structure
Section titled “MCP configuration structure”

Whether configuring custom servers for the Antigravity App, Antigravity IDE, Antigravity CLI, or a plugin (<plugin-root>/mcp_config.json), mcp_config.json follows a standardized JSON schema. The root object contains an mcpServers map where each key is a unique server identifier:

{ "mcpServers": { "sqlite-explorer": { "command": "node", "args": ["/usr/local/bin/sqlite-mcp-server.js"], "env": { "SQLITE_DB_PATH": "/var/data/app.db" } }, "my-remote-server": { "serverUrl": "https://api.example.com/mcp/", "headers": { "Authorization": "Bearer YOUR_API_TOKEN" } } }}

### MCP configuration properties
Section titled “MCP configuration properties”

Each server entry under mcpServers must specify one transport property (command for a local stdio server, or serverUrl for a remote Streamable HTTP server) and can include any of the optional properties below:

PropertyTypeDefaultDescription

commandstringRequired for stdioExecutable path or command name used to launch a local stdio MCP server process.

serverUrlstringRequired for remoteEndpoint URL of a remote MCP server that uses the Streamable HTTP transport. You can also use url.

argsstring[][]Command-line arguments passed to the command executable (stdio transport only).

envobject{}Key-value map of environment variables injected into the local stdio server process.

cwdstring—Working directory used when spawning a local stdio server process.

headersobject{}Custom HTTP request headers sent with remote serverUrl connections (for example, Authorization or API key headers).

authProviderTypestring—Built-in authentication provider. Set to "google_credentials" to attach Google Application Default Credentials (ADC).

oauthobject—Manual OAuth 2.0 client credentials (clientId and optional clientSecret) for remote servers that do not support Client ID Metadata Documents (CIMD) or Dynamic Client Registration (DCR).

disabledbooleanfalseWhen true, suspends the server connection without removing its configuration from mcp_config.json.

enabledToolsstring[]—Allowlist of tool names exposed to the agent from this server. When set, all other tools on the server are hidden.

disabledToolsstring[][]Denylist of tool names withheld from the agent.

toolsobject—Per-tool settings keyed by tool name (tools.<toolName>). eager (boolean) registers the tool upfront instead of lazily (see Tool loading). background ("off" or "always") controls background execution: "always" runs the tool’s calls as background tasks, and "off" runs them in the foreground.

timeoutSecondsinteger180 per tool call, 300 to connectTimeout, in seconds, for connecting to the server and listing its tools, and for each tool call. A negative value, such as -1, turns both off. See MCP server timeouts.

### MCP server timeouts
Section titled “MCP server timeouts”

By default, Antigravity waits up to 5 minutes for an MCP server to connect and list its tools, and up to 3 minutes for each tool call. A tool call that runs longer fails with an error that names the server and the limit, for example:

MCP tool call to server "sqlite-explorer" timed out after 3m0s

If a server’s tools need more time, set timeoutSeconds in that server’s entry:

- A positive value, in seconds, replaces both limits. For example, 600 lets each tool call run for up to 10 minutes.

- A negative value, such as -1, turns off both limits.

- 0, or leaving timeoutSeconds unset, keeps the defaults.

Because the same value limits how long the server has to connect, a small value can stop a slow-starting server from connecting.

The following example lets each tool call on the sqlite-explorer server run for up to 10 minutes:

{ "mcpServers": { "sqlite-explorer": { "command": "node", "args": ["/usr/local/bin/sqlite-mcp-server.js"], "timeoutSeconds": 600 } }}

## Tool loading: lazy vs. eager
Section titled “Tool loading: lazy vs. eager”

Connected MCP servers can expose dozens of tools with large JSON schemas. Loading every tool definition into the model’s context window on every turn consumes tokens and increases latency, even when those tools aren’t used. To keep context usage low, Antigravity supports both lazy and eager tool loading.

### Lazy loading (default)
Section titled “Lazy loading (default)”

By default, all enabled MCP tools are lazy-loaded:

- Schema caching on disk: When an MCP server connects, Antigravity writes each tool’s JSON schema (name, description, and parameters) to <app-data-dir>/mcp/<serverName>/<toolName>.json (~/.gemini/antigravity/mcp/<serverName>/ in the Antigravity App and Antigravity IDE, or ~/.gemini/antigravity-cli/mcp/<serverName>/ in the Antigravity CLI), along with an optional instructions.md file if the server provides instructions during initialization.

- Compact system prompt: Antigravity includes the exact <app-data-dir>/mcp/<serverName> directory path in the agent’s system prompt (so you don’t need to know the path for the agent to work) and lists each server’s tool names, grouped under Eager and Lazy, instead of full declarations.

- On-demand invocation: When the agent needs a lazy-loaded tool, it reads <app-data-dir>/mcp/<serverName>/<toolName>.json to inspect the tool’s parameters and then invokes the tool through the built-in call_mcp_tool tool (passing ServerName, ToolName, and Arguments).

### Eager loading
Section titled “Eager loading”

When an enabled tool is configured with "eager": true, Antigravity registers its full description and parameter schema upfront in the model’s native tool declarations as mcp_<serverName>_<toolName> (listed under Eager in the system prompt).

- Direct invocation: The agent calls mcp_<serverName>_<toolName> directly in a single turn without reading the schema file from disk or calling call_mcp_tool.

- Higher token footprint: Because the tool’s full schema is sent to the model on every turn, reserve eager loading for frequently used core tools where saving an extra file-read step outweighs the per-turn token cost.

### Configure eager tools
Section titled “Configure eager tools”

To eagerly load specific tools from an MCP server, add a tools map to the server’s entry in mcp_config.json and set "eager": true for each tool you want pre-registered:

{ "mcpServers": { "sqlite-explorer": { "command": "node", "args": ["/usr/local/bin/sqlite-mcp-server.js"], "env": { "SQLITE_DB_PATH": "/var/data/app.db" }, "tools": { "read_query": { "eager": true }, "list_tables": { "eager": true } } } }}

Any enabled tools on the server not listed with "eager": true remain lazy-loaded by default. Eager vs. lazy loading is evaluated after enabledTools and disabledTools are applied, so "eager": true only affects enabled tools; a tool marked "eager": true that is also in disabledTools, or missing from a non-empty enabledTools list, stays hidden.

## MCP authentication
Section titled “MCP authentication”

Connected MCP servers can securely authenticate against external services using built-in Google credentials, automatic OAuth flows, or custom HTTP headers.

### Google credentials
Section titled “Google credentials”

Set authProviderType to "google_credentials" to use Google Application Default Credentials (ADC):

{ "mcpServers": { "my-gcp-service": { "serverUrl": "https://example.googleapis.com/mcp/", "authProviderType": "google_credentials" } }}

This requires Application Default Credentials to be configured locally. To set them up, run:

gcloud auth application-default login

If you previously logged in, ensure your quota project is set by running:

gcloud auth application-default set-quota-project {QUOTA_PROJECT}

### OAuth
Section titled “OAuth”

Antigravity automatically handles OAuth 2.0 with Proof Key for Code Exchange (PKCE) for remote MCP servers that support Client ID Metadata Documents (CIMD) or Dynamic Client Registration (DCR). For these servers, no additional client configuration is needed:

{ "mcpServers": { "oauth-server": { "serverUrl": "https://api.example.com/mcp/" } }}

When connecting to an OAuth-protected MCP server, Antigravity discovers the server’s Protected Resource Metadata (/.well-known/oauth-protected-resource, whose resource value must match the MCP server URL) and the first entry in authorization_servers (/.well-known/oauth-authorization-server or /.well-known/openid-configuration), then resolves client credentials in the following order:

- Manual or pre-registered client credentials: Uses oauth.clientId (and optional oauth.clientSecret) if specified in mcp_config.json, or a pre-registered OAuth client configured for a built-in or Marketplace integration.

- Client ID Metadata Document (CIMD)(local surfaces only): Uses Antigravity’s hosted metadata URL as the client_id if the authorization server metadata includes "client_id_metadata_document_supported": true (supported in Antigravity App, Antigravity CLI, and Antigravity IDE 2.6.0 or later; not used by Remote Agents).

- Dynamic Client Registration (DCR): Registers a client dynamically via RFC 7591 if the authorization server metadata includes a registration_endpoint.

#### Redirect URIs and Dynamic Client Registration
Section titled “Redirect URIs and Dynamic Client Registration”

Antigravity uses different OAuth redirect URIs and DCR client names on local surfaces versus Remote Agents:

Antigravity surfaceOAuth redirect URIDCR client_nameSupported client registration

Antigravity App, CLI, and IDE (local)https://antigravity.google/oauth-callbackGoogle AntigravityManual oauth credentials, CIMD, or DCR

Remote Agents (antigravity.google.com)https://antigravity.google.com/oauth/callbackGoogle Antigravity RemotePre-registered OAuth client or DCR

Configure your OAuth authorization server based on how it handles client registration and redirect URIs:

- Open Dynamic Client Registration (RFC 7591): If your authorization server exposes a registration_endpoint and accepts any https:// redirect URI, no manual allowlist entry or pre-registered client is needed. Antigravity dynamically registers its own client (Google Antigravity locally and Google Antigravity Remote on Remote Agents) and sends the matching callback URI automatically.

- Dynamic Client Registration with a redirect URI allowlist: If your authorization server restricts redirect_uris during registration, allowlist bothhttps://antigravity.google/oauth-callback (local surfaces) and https://antigravity.google.com/oauth/callback (Remote Agents) so sign-in succeeds across every surface.

- No Dynamic Client Registration: Register both redirect URIs (https://antigravity.google/oauth-callback and https://antigravity.google.com/oauth/callback) on your OAuth client. On local surfaces, you can alternatively support CIMD or provide manual oauth credentials in mcp_config.json. Because Remote Agents does not use CIMD, servers without DCR require a pre-registered OAuth client for Remote Agents (for published Marketplace plugins, see OAuth for local surfaces and Remote Agents).

#### Client ID Metadata Document (CIMD)
Section titled “Client ID Metadata Document (CIMD)”

Antigravity publishes its OAuth Client ID Metadata Document for local surfaces (Antigravity App, Antigravity CLI, and Antigravity IDE 2.6.0 or later) at the following URL (Remote Agents uses Dynamic Client Registration or a pre-registered OAuth client instead of CIMD):

https://antigravity.google/oauth/client-metadata.json

MCP servers and OAuth authorization servers can use CIMD to authenticate local Antigravity clients without requiring dynamic client registration or manual per-user clientId setup:

- Advertise "client_id_metadata_document_supported": true, "code_challenge_methods_supported": ["S256"] (PKCE is required), and a non-empty issuer in your authorization server metadata (/.well-known/oauth-authorization-server or /.well-known/openid-configuration).

- When initiating the OAuth flow, Antigravity sends client_id=https://antigravity.google/oauth/client-metadata.json, redirect_uri=https://antigravity.google/oauth-callback, an S256 PKCE challenge, and the RFC 8707 resource parameter in the authorization and token requests.

- Your authorization server can either fetch and validate the JSON document from https://antigravity.google/oauth/client-metadata.json dynamically, or pre-allowlist that URL as a public client ID with https://antigravity.google/oauth-callback as the redirect URI.

For reference, https://antigravity.google/oauth/client-metadata.json serves the following metadata:

{ "client_id": "https://antigravity.google/oauth/client-metadata.json", "client_name": "Google Antigravity", "client_uri": "https://antigravity.google", "logo_uri": "https://antigravity.google/assets/image/brand/antigravity-icon__full-color.png", "redirect_uris": [ "https://antigravity.google/oauth-callback" ], "grant_types": [ "authorization_code", "refresh_token" ], "response_types": [ "code" ], "token_endpoint_auth_method": "none"}

#### Manual client credentials
Section titled “Manual client credentials”

If the server supports neither CIMD nor dynamic client registration, you can provide your client credentials manually:

{ "mcpServers": { "oauth-server": { "serverUrl": "https://api.example.com/mcp/", "oauth": { "clientId": "your-client-id", "clientSecret": "your-client-secret" } } }}

If you provide client credentials manually or register a pre-registered OAuth client, ensure the matching redirect URI is registered in your OAuth provider (register both if your MCP server is also used with Remote Agents):

# Antigravity App, Antigravity CLI, and Antigravity IDEhttps://antigravity.google/oauth-callback# Antigravity Remote Agents (antigravity.google.com)https://antigravity.google.com/oauth/callback

#### Authenticate a server
Section titled “Authenticate a server”

To connect to an OAuth-enabled server:

-
In the Antigravity App, click Customizations in the sidebar, and then click Installed.

-
Under MCP Servers, click Authenticate next to the server.

-
Complete authentication in your browser and copy the authorization code.

-
Paste the code into the Enter authorization code field and click Submit.

Once authenticated, the server reconnects automatically.

Access tokens are stored in ~/.gemini/antigravity/mcp_oauth_tokens.json. Expired tokens are refreshed automatically, and invalid tokens are removed.

### Custom headers
Section titled “Custom headers”

For remote servers that require custom HTTP headers (such as API keys or bearer tokens), add them to the headers object. For example:

{ "mcpServers": { "my-remote-server": { "serverUrl": "https://api.example.com/mcp/", "headers": { "Authorization": "Bearer YOUR_API_TOKEN" } } }}

## MCP permissions and access control
Section titled “MCP permissions and access control”

Access to Model Context Protocol tools and resources is governed by Antigravity’s permissions system. By default, unconfigured MCP tools run in Ask mode, requiring your approval before execution. You can allow specific tools or entire servers in your policy configuration:

- mcp(server/tool): Matches a specific tool on a specific server.

- mcp(server/*): Matches all tools on a specified server.

- mcp(*): Global wildcard matching any MCP tool across all connected servers.

## Supported MCP servers
Section titled “Supported MCP servers”

Browse and install pre-configured MCP integrations across databases, developer tools, CI/CD, design, security, cloud, and productivity services in the Antigravity Marketplace or from the built-in MCP Store in Antigravity IDE:
Open Marketplace in AntigravityBrowse all Marketplace plugins

### Example: search Google developer docs
Section titled “Example: search Google developer docs”

The Google Developer Knowledge MCP server lets Antigravity search and read official, up-to-date Google developer documentation, including Android, Firebase, Google Cloud, Google Maps Platform, and the Antigravity docs on this site, so the agent can check the current API before it writes code rather than relying only on its training data. It exposes three tools: search_documents, get_documents, and answer_query.

Open the Google Developer Knowledge plugin directly in the Antigravity App, install it from the MCP Store as described in Getting started by surface, or run its CLI install command below. It connects with your Google credentials, so no API key is needed. For a shared workspace config, follow the Antigravity steps in the Developer Knowledge documentation.
Open in Antigravity

Once connected, you can ask the agent to ground its work in the docs. For example:

Look up the current Antigravity hooks documentation and add a PreToolUse hook that blocks shell commands which modify files outside this workspace.

## Next steps
Section titled “Next steps”

- How AI agents work: See how MCP tool calls fit into the agent loop alongside built-in tools and swarms.

- MCP Apps: Attach interactive HTML views to MCP tools in the Antigravity App.

- Build with Google: Enable curated Google ecosystem bundles that combine skills and MCP servers.
