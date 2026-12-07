package org.randomcodemonkey.stacker.controller;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.randomcodemonkey.stacker.docker.DockerException;
import org.randomcodemonkey.stacker.mcp.McpTools;
import org.randomcodemonkey.stacker.service.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.ObjectMapper;

/**
 * Minimal MCP server over streamable HTTP: JSON-RPC requests on {@code POST /mcp}, authenticated
 * with a stacker API token. Supports initialize, ping, tools/list and tools/call.
 */
@RestController
public class McpController {

  private static final Logger LOGGER = LoggerFactory.getLogger(McpController.class);
  private static final String PROTOCOL_VERSION = "2025-06-18";
  private static final String SERVER_VERSION = "0.1.0";

  private final McpTools tools;
  private final ObjectMapper mapper;

  public McpController(McpTools tools, @Qualifier("jsonObjectMapper") ObjectMapper mapper) {
    this.tools = tools;
    this.mapper = mapper;
  }

  @PostMapping(value = "/mcp", produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<Object> handle(@RequestBody Map<String, Object> request) {
    Object id = request.get("id");
    String method = String.valueOf(request.get("method"));
    Map<String, Object> params = object(request.get("params"));

    if (method.startsWith("notifications/")) {
      return ResponseEntity.accepted().build();
    }

    try {
      Object result =
          switch (method) {
            case "initialize" -> Map.of(
                "protocolVersion", PROTOCOL_VERSION,
                "capabilities", Map.of("tools", Map.of("listChanged", false)),
                "serverInfo", Map.of("name", "stacker", "version", SERVER_VERSION));
            case "ping" -> Map.of();
            case "tools/list" -> Map.of("tools", toolList());
            case "tools/call" -> callTool(params);
            default -> throw new RpcException(-32601, "method not found: " + method);
          };
      return ResponseEntity.ok(result(id, result));
    } catch (RpcException e) {
      return ResponseEntity.ok(error(id, e.code, e.getMessage()));
    } catch (ApiException e) {
      return ResponseEntity.ok(error(id, -32602, e.getMessage()));
    } catch (RuntimeException e) {
      LOGGER.warn("MCP {} failed: {}", method, e.getMessage());
      return ResponseEntity.ok(error(id, -32603, e.getMessage()));
    }
  }

  private List<Map<String, Object>> toolList() {
    return tools.list().stream()
        .map(
            tool ->
                Map.<String, Object>of(
                    "name", tool.name(),
                    "description", tool.description(),
                    "inputSchema", tool.inputSchema()))
        .toList();
  }

  private Map<String, Object> callTool(Map<String, Object> params) {
    String name = String.valueOf(params.get("name"));
    McpTools.Tool tool = tools.find(name);
    if (tool == null) {
      throw new RpcException(-32602, "unknown tool: " + name);
    }
    Map<String, Object> arguments = object(params.get("arguments"));
    try {
      Object output = tool.handler().apply(arguments);
      String text = output instanceof String string ? string : mapper.writeValueAsString(output);
      return Map.of("content", List.of(Map.of("type", "text", "text", text)), "isError", false);
    } catch (ApiException | DockerException e) {
      return Map.of(
          "content", List.of(Map.of("type", "text", "text", e.getMessage())), "isError", true);
    } catch (RuntimeException e) {
      return Map.of(
          "content", List.of(Map.of("type", "text", "text", e.getMessage())), "isError", true);
    }
  }

  private static Map<String, Object> object(Object value) {
    if (value instanceof Map<?, ?> map) {
      Map<String, Object> result = new LinkedHashMap<>();
      map.forEach((key, entry) -> result.put(String.valueOf(key), entry));
      return result;
    }
    return Map.of();
  }

  private static Map<String, Object> result(Object id, Object result) {
    Map<String, Object> message = new LinkedHashMap<>();
    message.put("jsonrpc", "2.0");
    message.put("id", id);
    message.put("result", result);
    return message;
  }

  private static Map<String, Object> error(Object id, int code, String message) {
    Map<String, Object> error = new LinkedHashMap<>();
    error.put("code", code);
    error.put("message", message);
    Map<String, Object> envelope = new LinkedHashMap<>();
    envelope.put("jsonrpc", "2.0");
    envelope.put("id", id);
    envelope.put("error", error);
    return envelope;
  }

  private static final class RpcException extends RuntimeException {
    private final int code;

    private RpcException(int code, String message) {
      super(message);
      this.code = code;
    }
  }
}
