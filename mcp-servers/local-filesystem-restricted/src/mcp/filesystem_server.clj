(ns mcp.filesystem-server
  "Implements a very basic MCP server inspired by https://medium.com/@kikimiumiu/i-built-my-first-mcp-server-and-now-claude-controls-my-files-safely-11b8d0ea37bd.
  It gives access ONLY to the directories specified in the 'MCP_FILESYSTEM_ALLOWED_DIRS' env var.
  Multiple directories must be separated by ':'."
  (:gen-class)
  (:require [clojure.data.json :as json]
            [clojure.java.io :as io]
            [clojure.string :as str])
  (:import [java.nio.file Files Paths LinkOption]
           [java.nio.file.attribute BasicFileAttributes]
           [java.io File]))

;; Configuration - allowed directories for security
(defonce allowed-directories (atom []))

(defn expand-path
  "Expand ~ to user home directory"
  [path]
  (str/replace path #"^~" (System/getProperty "user.home")))

(defn validate-path
  "Validate that the path is within allowed directories"
  [path]
  (let [resolved-path (.toAbsolutePath (.normalize (Paths/get path (into-array String []))))]
    (if (some (fn [allowed-dir]
                (let [allowed-path (.toAbsolutePath (.normalize (Paths/get (expand-path allowed-dir) (into-array String []))))]
                  (.startsWith resolved-path allowed-path)))
              @allowed-directories)
      resolved-path
      (throw (ex-info "Access denied: path not in allowed directories"
                      {:path path :resolved (.toString resolved-path)})))))

(defn read-file-tool
  "Read the contents of a file"
  [path]
  (try
    (let [file-path (validate-path path)
          file (.toFile file-path)]
      (if-not (.exists file)
        {:error (str "File not found: " path)}
        (if-not (.isFile file)
          {:error (str "Path is not a file: " path)}
          (try
            {:content [{:type "text" :text (str "Contents of " path ":\n\n" (slurp file))}]}
            (catch Exception e
              (let [size (.length file)]
                {:content [{:type "text"
                            ;; TODO: the error msg might be misleading
                           :text (str "Binary file " path " (" size " bytes) - cannot display as text")}]}))))))
    (catch Exception e
      {:error (.getMessage e)})))

(comment
  (reset! allowed-directories (mapv expand-path ["~/.clojure"]))
  (read-file-tool "/Users/jumar/.clojure/deps.edn")
  )


(defn write-file-tool
  "Write content to a file"
  [path content]
  (try
    (let [file-path (validate-path path)
          file (.toFile file-path)]
      (.mkdirs (.getParentFile file))
      (spit file content)
      {:content [{:type "text"
                 :text (str "Successfully wrote " (count content) " characters to " path)}]})
    (catch Exception e
      {:error (.getMessage e)})))

(defn list-directory-tool
  "List contents of a directory"
  [path]
  (try
    (let [dir-path (validate-path path)
          dir (.toFile dir-path)]
      (if-not (.exists dir)
        {:error (str "Directory not found: " path)}
        (if-not (.isDirectory dir)
          {:error (str "Path is not a directory: " path)}
          (let [items (sort-by #(.getName %) (.listFiles dir))
                lines (map (fn [^File item]
                            (let [icon (if (.isDirectory item) "📁" "📄")
                                  size (if (.isFile item)
                                        (str " (" (.length item) " bytes)")
                                        "")]
                              (str icon " " (.getName item) size)))
                          items)
                content (if (empty? lines)
                         (str "Contents of " path ":\n\n(empty directory)")
                         (str "Contents of " path ":\n\n" (str/join "\n" lines)))]
            {:content [{:type "text" :text content}]}))))
    (catch Exception e
      {:error (.getMessage e)})))

(defn create-directory-tool
  "Create a new directory"
  [path]
  (try
    (let [dir-path (validate-path path)
          dir (.toFile dir-path)]
      (.mkdirs dir)
      {:content [{:type "text"
                 :text (str "Successfully created directory: " path)}]})
    (catch Exception e
      {:error (.getMessage e)})))

(defn delete-file-tool
  "Delete a file or directory"
  [path]
  (try
    (let [file-path (validate-path path)
          file (.toFile file-path)]
      (if-not (.exists file)
        {:error (str "Path not found: " path)}
        (do
          (if (.isDirectory file)
            (do
              (doseq [f (file-seq file)]
                (io/delete-file f))
              {:content [{:type "text"
                         :text (str "Successfully deleted directory: " path)}]})
            (do
              (.delete file)
              {:content [{:type "text"
                         :text (str "Successfully deleted file: " path)}]})))))
    (catch Exception e
      {:error (.getMessage e)})))

(defn get-file-info-tool
  "Get information about a file or directory"
  [path]
  (try
    (let [file-path (validate-path path)
          file (.toFile file-path)]
      (if-not (.exists file)
        {:error (str "Path not found: " path)}
        (let [attrs (Files/readAttributes file-path BasicFileAttributes (into-array LinkOption []))
              info-lines [(str "Path: " path)
                         (str "Type: " (if (.isDirectory file) "Directory" "File"))
                         (str "Size: " (.size attrs) " bytes")
                         (str "Modified: " (.lastModifiedTime attrs))
                         (str "Created: " (.creationTime attrs))]]
          {:content [{:type "text"
                     :text (str/join "\n" info-lines)}]})))
    (catch Exception e
      {:error (.getMessage e)})))

(defn search-files-tool
  "Search for files by name pattern"
  [directory pattern recursive]
  (try
    (let [dir-path (validate-path directory)
          dir (.toFile dir-path)]
      (if-not (.exists dir)
        {:error (str "Directory not found: " directory)}
        (if-not (.isDirectory dir)
          {:error (str "Path is not a directory: " directory)}
          (let [pattern-re (re-pattern (str/replace pattern #"\*" ".*"))
                matches (if recursive
                         (->> (file-seq dir)
                              (filter #(.isFile %))
                              (filter #(re-matches pattern-re (.getName %)))
                              (map #(.getPath %)))
                         (->> (.listFiles dir)
                              (filter #(.isFile %))
                              (filter #(re-matches pattern-re (.getName %)))
                              (map #(.getPath %))))
                content (if (empty? matches)
                         (str "No files found matching '" pattern "' in " directory)
                         (str "Found " (count matches) " files matching '" pattern "' in " directory ":\n\n"
                              (str/join "\n" (map #(str "📄 " %) (sort matches)))))]
            {:content [{:type "text" :text content}]}))))
    (catch Exception e
      {:error (.getMessage e)})))

(def tools
  [{:name "read_file"
    :description "Read the contents of a file"
    :inputSchema {:type "object"
                  :properties {:path {:type "string"
                                     :description "Path to the file to read"}}
                  :required ["path"]}}
   {:name "write_file"
    :description "Write content to a file"
    :inputSchema {:type "object"
                  :properties {:path {:type "string"
                                     :description "Path to the file to write"}
                              :content {:type "string"
                                       :description "Content to write to the file"}}
                  :required ["path" "content"]}}
   {:name "list_directory"
    :description "List contents of a directory"
    :inputSchema {:type "object"
                  :properties {:path {:type "string"
                                     :description "Path to the directory to list"}}
                  :required ["path"]}}
   {:name "create_directory"
    :description "Create a new directory"
    :inputSchema {:type "object"
                  :properties {:path {:type "string"
                                     :description "Path to the directory to create"}}
                  :required ["path"]}}
   {:name "delete_file"
    :description "Delete a file or directory"
    :inputSchema {:type "object"
                  :properties {:path {:type "string"
                                     :description "Path to the file or directory to delete"}}
                  :required ["path"]}}
   {:name "get_file_info"
    :description "Get information about a file or directory"
    :inputSchema {:type "object"
                  :properties {:path {:type "string"
                                     :description "Path to the file or directory"}}
                  :required ["path"]}}
   {:name "search_files"
    :description "Search for files by name pattern"
    :inputSchema {:type "object"
                  :properties {:directory {:type "string"
                                          :description "Directory to search in"}
                              :pattern {:type "string"
                                       :description "File name pattern to search for (supports wildcards)"}
                              :recursive {:type "boolean"
                                         :description "Whether to search recursively"
                                         :default false}}
                  :required ["directory" "pattern"]}}])

(defn handle-tool-call
  "Handle tool calls"
  [tool-name arguments]
  (case tool-name
    "read_file" (read-file-tool (:path arguments))
    "write_file" (write-file-tool (:path arguments) (:content arguments))
    "list_directory" (list-directory-tool (:path arguments))
    "create_directory" (create-directory-tool (:path arguments))
    "delete_file" (delete-file-tool (:path arguments))
    "get_file_info" (get-file-info-tool (:path arguments))
    "search_files" (search-files-tool (:directory arguments)
                                     (:pattern arguments)
                                     (:recursive arguments false))
    {:error (str "Unknown tool: " tool-name)}))

(defn handle-request
  "Handle incoming JSON-RPC requests"
  [request]
  (let [method (:method request)
        {tool-name :name args :arguments :as params} (:params request)
        id (:id request)]
    (case method
      "initialize"
      {:jsonrpc "2.0"
       :id id
       :result {:protocolVersion "2024-11-05"
               :capabilities {:tools {:listChanged false}}
               :serverInfo {:name "filesystem-server"
                           :version "0.1.0"}}}

      "tools/list"
      {:jsonrpc "2.0"
       :id id
       :result {:tools tools}}

      "tools/call"
      (let [result (handle-tool-call tool-name args )]
        {:jsonrpc "2.0"
         :id id
         :result (if (:error result)
                  {:content [{:type "text" :text (:error result)}]
                   :isError true}
                  result)})

      {:jsonrpc "2.0"
       :id id
       :error {:code -32601
              :message (str "Method not found: " method)}})))

(defn -main
  "Main entry point for the MCP server" [& args]
  ;; Configure allowed directories from environment variable
  (when-let [custom-dirs (System/getenv "MCP_FILESYSTEM_ALLOWED_DIRS")]
    (reset! allowed-directories
            (mapv expand-path (str/split custom-dirs #":"))))

  (binding [*out* *err*]
    (println "Filesystem MCP Server starting...")
    (println "Allowed directories:" @allowed-directories))

  ;; Read from stdin and write to stdout
  (loop []
    (when-let [line (read-line)]
      (try
        (let [request (json/read-str line :key-fn keyword)
              response (handle-request request)]
          (println (json/write-str response))
          (flush))
        (catch Exception e
          (binding [*out* *err*]
            (println "Error processing request:" (.getMessage e)))))
      (recur))))


(comment
  (reset! allowed-directories [])

  ;;
  )
