# MCP server for restricted local filesystem access.

Inspired by https://medium.com/@kikimiumiu/i-built-my-first-mcp-server-and-now-claude-controls-my-files-safely-11b8d0ea37bd


## Using Claude to generate the MCP server code

### Prompt

> I'd like to create a Clojure app that implements an "local" MCP server running on my machine that gives access to specific files on the host. Like what they did here: https://medium.com/@kikimiumiu/i-built-my-first-mcp-server-and-now-claude-controls-my-files-safely-11b8d0ea37bd
But in .Clojure

### Claude's instructions

#### What You Get

1. filesystem_server.clj - The main server implementation with:

- All 7 file operations (read, write, list, create, delete, info, search)
- Path validation for security
- JSON-RPC 2.0 protocol handling
- MCP protocol support


2. deps.edn - Clojure dependency configuration with:

- Required libraries (Clojure, data.json)
- Run alias for development
- Uberjar alias for building standalone executable


3. README.md - Complete setup and usage guide
- NOTE: this wasn't really included

#### Key Features
Security Model (same as the Python version):

Only accesses directories you explicitly allow
Path validation prevents directory traversal attacks
All paths are resolved to absolute canonical form

File Operations:

✅ Read file contents
✅ Write files
✅ List directories
✅ Create directories
✅ Delete files/folders
✅ Get file metadata
✅ Search with wildcards



## Build & Run

### Build uberjar & run it

```
$ clj -X:uberjar
...
Building uber jar: target/filesystem-mcp-server.jar

$ MCP_FILESYSTEM_ALLOWED_DIRS=/Users/jumar/.clojure java -jar target/filesystem-mcp-server.jar
Filesystem MCP Server starting...
Allowed directories: [/Users/jumar/.clojure]
```

### Run with clojure

```
$ MCP_FILESYSTEM_ALLOWED_DIRS=/Users/jumar/.clojure clojure -M:run

Filesystem MCP Server starting...
Allowed directories: [/Users/jumar/.clojure]
```


## Configure Claude Desktop 

Save the following JSON in the `~/Library/Application Support/Claude/claude_desktop_config.json` file.

```
{
  "mcpServers": {
    "filesystem": {
      "command": "/Users/jumar/.jenv/shims/java",
      "args": ["-jar", "/Users/jumar/workspace/ai-experiments/mcp-servers/local-filesystem-restricted/target/filesystem-mcp-server.jar"],
      "env": {
        "MCP_FILESYSTEM_ALLOWED_DIRS": "/Users/jumar/.clojure"
      }
    }
  }
}
```
