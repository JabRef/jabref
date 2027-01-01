---
nav_order: 87
parent: Decision Records
---

# Offer JabRef to external AI agents via an HTTP endpoint with a skill and via MCP
`adr~external-ai-agent-access~1`

## Context and Problem Statement

JabRef generates embeddings for the PDFs linked to the entries of a library ([ADR-0035](0035-generate-embeddings-online.md), [ADR-0037](0037-rag-architecture-implementation.md), [ADR-0058](0058-use-djl-for-embeddings.md)).
Only JabRef's own AI chat can use them.
An external AI agent (Claude Code, Cursor, Claude Desktop, ...) working on a paper next to the library cannot ask "which of my PDFs say something about X?":
`jabkit` has no AI command, `jabsrv` has no AI resource, and the embeddings store is locked by the running JabRef.

There are two directions, which this ADR keeps apart:

* JabRef as **server**: external agents call JabRef. This is decided here.
* JabRef as **client**: JabRef's AI chat calls tools. This is the view of [issue 1164](https://github.com/JabRef/jabref-issue-melting-pot/issues/1164) and is **not** decided here.

Issue 1164 raises a concern which applies to both directions: MCP tool definitions consume context window, 60k to 300k tokens for large tool libraries.
It proposes progressive disclosure as strategy to save tokens.

How does JabRef offer its functionality - first: semantic search over the embeddings of linked PDFs - to external AI agents?

## Decision Drivers

* Works while the JabRef GUI is running, since that is when the user works with the library.
* The query has to be embedded with the same model (and the same input prefix) as the stored chunks.
* Low context-window cost for the agent (issue 1164).
* Reaches many agents, not only one vendor's.
* Agents do not depend on JabRef's internal storage format.
* Full-text chunks of the user's PDFs do not leave the machine unnoticed.

## Considered Options

* Skill and HTTP endpoint in `jabsrv`
* MCP server in `jabsrv`
* `jabkit` command reading the embeddings store
* External reader of the embeddings store
* Other tool protocols (LTP, TCP)

For the MCP server, there are two options for the implementation:

* MCP endpoint built with the MCP Java SDK
* MCP endpoint written by hand

## Decision Outcome

Chosen option: "Skill and HTTP endpoint in `jabsrv`" together with "MCP server in `jabsrv`", because both run inside the JabRef which already holds the embeddings store and the embedding model, the skill has a small discovery cost, and MCP reaches the agents which cannot use skills.

The options do not exclude each other, and all of them can be offered at the same time.
This ADR therefore does not select one interface: it records the order of delivery and the requirements on access control, privacy, workload, and storage, which hold for every interface offered to external agents, including later ones such as the `jabkit` command.

Both are thin layers over one service (`SemanticSearch`).
The service does not wrap `EmbeddingsSearchResponseEngine`, which serves the chat about a few selected entries: it hashes the linked files once per entry and once more per match, which is too slow for a whole library, and it returns neither the score nor the file.
The realization has two steps:

1. HTTP endpoint (`POST libraries/{id}/ai/search`: query, maximum number of results, minimum score → citation key, page, score, chunk text) and a skill in `skills/users/` calling it.
2. MCP server on the same Grizzly server (`/mcp`), in a separate pull request, closing [issue 931](https://github.com/JabRef/jabref-issue-melting-pot/issues/931).

The requirements below hold for both steps.
They are part of this decision and have to be fulfilled before step 1 ships.

Access control:

* The server binds to the loopback interface only (as today, `RemotePreferences#getIpAddress`).
* This alone does not protect the PDF chunks: any web page opened in the user's browser can send requests to localhost. The AI resource and `/mcp` therefore validate the `Origin` header of each request and answer `403 Forbidden` if it is present and not a loopback origin (`localhost`, `127.0.0.1`, `[::1]`), as the [MCP transport specification](https://modelcontextprotocol.io/specification/2026-07-28/basic/transports/streamable-http#security--endpoint) requires. They do not send `Access-Control-Allow-Origin: *`.
* Decision: `Origin` validation is not treated as authentication, since every local process can omit the header. Each request has to carry `Authorization: Bearer <token>`; without the valid token, it is answered with `401 Unauthorized`. JabRef generates the token at random; the user reads and regenerates it in the preferences next to "Enable HTTP server" and hands it to the agent.
* A caller reaches the libraries opened in the running JabRef only, addressed by their id; no parameter takes a file path. The token is valid for all opened libraries: there are no permissions per library.

Privacy and workload:

* Available only if the HTTP server is enabled. The semantic search additionally needs the AI features to be enabled; the other MCP tools work without them.
* Query and chunks are embedded on the user's machine ([ADR-0058](0058-use-djl-for-embeddings.md)): a search sends no PDF text to a provider. Enabling the AI features is the consent which covers this. Decision: if an embedding model running online is added, its use on behalf of an agent (query and ingestion) needs a separate opt-in, which is off by default.
* A search triggers the ingestion of the linked files which are not yet ingested. It does not wait for it, since ingestion can take minutes: the response contains the results from what is ingested and reports the linked files which are still pending.
* Decision: the user controls this with the existing preference "Automatically generate embeddings for new entries". If it is disabled, a search starts no ingestion and only reports the files as pending.
* Pending ingestion is deduplicated by file: at most one ingestion task exists per file, however often it is searched and however many entries link it. Agent-triggered ingestion runs in the same queue as the ingestion started by the GUI and adds no parallelism.
* The server enforces the limits, not the skill: a query has at most 2,000 characters, a response at most 50 chunks (the chunk size is bounded by the document splitter), and at most four searches run at the same time. A request exceeding a limit is rejected (`400`, respectively `429`), not truncated silently.

Storage (`MVStoreEmbeddingStore`):

* A search scans all entries of the file-hash map and computes the similarity for each chunk of the matching files, so its cost grows linearly with the number of stored chunks. Library-wide search is announced only after a benchmark with 100,000 chunks (about 1,000 PDFs) answers within two seconds; its result is recorded in this ADR. Otherwise, an index by file hash comes first.
* Adding and removing a chunk writes four maps (file hash, text, vector, page number) one after the other, and a search reads across them without lock or snapshot. Thread-safe maps do not make a chunk visible atomically. Consistency strategy: a read-write lock in the store guards the writes of one chunk against searches, and the "fully ingested" mark is the gate for the search: it is set after the last chunk of a file is stored (as today) and removed before its first chunk is removed (today: after).

Further constraints:

* The MCP server offers a small, fixed set of tools (list libraries, semantic search, library search, get entry). This is the answer to the context-window concern of issue 1164: the cost grows with number and size of the tool definitions, so the set is kept small.
* MCP is spoken over HTTP inside the running GUI, not over stdio.
* The MCP endpoint is written by hand as a Jersey resource and speaks only the current revision of the specification (2026-07-28). The [MCP Java SDK](https://github.com/modelcontextprotocol/java-sdk) is not used for now, see the pros and cons of "MCP endpoint built with the MCP Java SDK".
* This choice is provisional. It becomes final when an interoperability spike passes: the then current releases of Claude Code, Claude Desktop, Cursor, and VS Code (agent mode) each list the tools and run a semantic search against the endpoint. The tested versions are recorded in this ADR. If a client fails for a reason the endpoint cannot fix within the single revision, the SDK is reconsidered before step 2 ships.

### Consequences

* Good, because no second process has to open the locked store or load the embedding model.
* Good, because the skill loads only its name and description until it is used.
* Good, because MCP clients discover the tools without the user installing a skill.
* Good, because endpoint and MCP tool cannot drift apart: they share one service.
* Bad, because nothing works headless: the GUI has to run with the HTTP server enabled.
* Bad, because full-text chunks of PDFs become readable for every local process which can read the token.
* Bad, because the user has to hand the token to each agent.
* Bad, because two interfaces have to be documented and kept stable.
* Bad, because JabRef has to follow changes of the MCP specification itself.
* Bad, because MCP clients which only speak a revision with the `initialize` handshake (2025-11-25 and earlier) cannot connect.

### Confirmation

A `jablib` test runs the service on a filled embeddings store and checks citation key, page, score and chunk text of the result; `jabsrv` tests check the JSON of the endpoint and the messages of the MCP endpoint.
In addition:

* Access control and limits: `jabsrv` tests for a missing and a wrong token (`401`), a foreign `Origin` (`403`), and each limit.
* Storage: `jablib` tests run ingestion, deletion, and search concurrently; a search never returns a chunk without its text, page, or file, and none of a removed file. The benchmark is described under "Storage".
* MCP conformance: one test per rule of the transport the endpoint relies on - the request metadata (`MCP-Protocol-Version`, `Mcp-Method`, `Mcp-Name`, and `_meta`; missing or not matching the body: `400` with `HeaderMismatch`), an unsupported version (`400`, listing the supported ones), an unknown method (`404`, `-32601`), a notification (`202`), `GET` and `DELETE` (`405`), and tool arguments violating the input schema (tool error). The interoperability spike is described above.
* Skill: service and JSON tests do not show whether an agent uses the skill correctly. Following the [best practices for skills](https://agentskills.io/skill-creation/best-practices), the skill is run by an agent on representative tasks and the execution traces (not only the final answers) are reviewed, and the skill is refined from them. The trials cover activation (a question on the content of the PDFs activates the skill, a question on entry fields does not), the selection of the library if several are opened, a disabled HTTP server (the agent tells the user what to enable), pending ingestion (the agent names the files not searched), and citations (citation key and page of the answer are those of the returned chunk).

The service is linked to this decision by the OpenFastTrace tag `[impl->adr~external-ai-agent-access~1]`; `Needs: impl` is added to this ADR together with step 1.

## Pros and Cons of the Options

### Skill and HTTP endpoint in `jabsrv`

* Good, because skills are [progressive disclosure](https://agentskills.io/specification#progressive-disclosure): name and description are loaded at startup (small discovery cost), the full instructions only when the skill is activated.
* Good, because the endpoint is usable by anything speaking HTTP (`curl`, scripts, the browser extension).
* Good, because it extends the existing resource tree (`libraries/{id}/...`).
* Bad, because the user has to install the skill.
* Bad, because skills are not supported by all agents.
* Bad, because it needs the running GUI.

### MCP server in `jabsrv`

* Good, because it reaches Claude Desktop, Cursor, VS Code, and other MCP clients.
* Good, because tools are discovered by the client; nothing to install besides the server URL.
* Good, because MCP also offers "resources" and "prompts", which JabRef can use later.
* Neutral, because some clients load tool schemas on demand, which removes the context cost there.
* Bad, because tool definitions cost context in the other clients. Kept low by the small tool set.
* Bad, because it needs the running GUI.

### MCP endpoint built with the MCP Java SDK

Checked with version 2.2.0 of the [MCP Java SDK](https://github.com/modelcontextprotocol/java-sdk).

* Good, because changes of the specification arrive with a new version of the SDK.
* Good, because it is the reference implementation: header validation, version negotiation, error codes, and validation of tool arguments against their schema are done.
* Good, because resources, prompts, streaming responses, and progress are available if JabRef needs them.
* Bad, because `mcp-core` (about 25,000 source lines, of which about 6,500 serve a server on the current revision), `mcp-json-jackson3`, `reactor-core`, and `reactive-streams` are automatic modules, which JabRef's build rejects (`failOnAutomaticModules`); each needs a module patch.
* Bad, because its HTTP transports are servlets, so Grizzly needs a servlet layer next to Jersey.
* Bad, because it ships no GraalVM native-image metadata, which the `jabsrv` native image needs.
* Bad, because Reactor and the servlet API are added for one endpoint, also to `jabgui`.

### MCP endpoint written by hand

Revision 2026-07-28 of the specification removed the `initialize` handshake, sessions, and the GET stream: each request is a self-contained HTTP POST.
A server offering tools only has to answer three methods: `server/discover`, `tools/list`, and `tools/call`.
The endpoint is a Jersey resource next to the other resources of `jabsrv`.

* Good, because it adds no dependency: it uses Gson, which `jabsrv` already has.
* Good, because the tools are plain classes behind one interface; moving them to the SDK later replaces the resource only.
* Bad, because JabRef has to follow changes of the specification itself.
* Bad, because only the current revision is spoken.
* Bad, because completeness is not given by the SDK. The small size of the code is no evidence for it; the conformance checks and the interoperability spike (see "Confirmation") are.

The SDK can be reconsidered when it comes as proper Java modules or when JabRef needs more than tools.

### `jabkit` command reading the embeddings store

* Good, because it works headless and fits the existing skills, which all build on `jabkit`.
* Bad, because the store is exclusively locked while the GUI runs.
* Bad, because each call loads the embedding model in a new process.

Deferred; it can be added on top of the same service once there is a need for headless use.

### External reader of the embeddings store

* Good, because JabRef does not need to be changed.
* Bad, because of the same lock and model problems as the `jabkit` command.
* Bad, because it couples agents to the internal storage format ([ADR-0033](0033-store-chats-in-mvstore.md) for the MVStore choice), which then cannot change freely.

### Other tool protocols (LTP, TCP)

[Issue 1164](https://github.com/JabRef/jabref-issue-melting-pot/issues/1164) names the Lazy Tool Protocol and the Tool Call Protocol as alternatives to MCP. The issue refers to the Reddit thread ["Stop wasting your MCP context window"](https://www.reddit.com/r/LocalLLaMA/comments/1ptd60q/stop_wasting_your_mcp_context_window_ltp_lazy/), which presents LTP and is the source of the token numbers above.

* Good, because they are designed to save context.
* Bad, because no support in the targeted agents is known. This was not verified in depth.

The other alternatives of issue 1164 (tool calling via the chat template or the inference framework) concern JabRef as client and are out of scope.

## More Information

* Whether JabRef's AI chat uses MCP as a client is a separate decision.
* `CORSFilter` currently answers `Access-Control-Allow-Origin: *` for all resources of `jabsrv`, and the other resources need no token. Changing that for the existing resources is not decided here.
* Related: [ADR-0028](0028-http-return-bibtex-string.md), [ADR-0062](0062-separate-jabkit-commands-and-services.md).

<!-- markdownlint-disable-file MD022 -->
