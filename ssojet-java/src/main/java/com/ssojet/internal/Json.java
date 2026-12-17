package com.ssojet.internal;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.node.MissingNode;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * Lenient JSON reading: a field of the wrong type reads as absent instead of failing, as the
 * reference SDKs do. Internal.
 */
public final class Json {
  /** The shared mapper. */
  public static final ObjectMapper MAPPER =
      JsonMapper.builder()
          .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
          .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
          .build();

  private static final TypeReference<LinkedHashMap<String, Object>> MAP_TYPE =
      new TypeReference<>() {};

  private Json() {}

  /**
   * Parses text, or returns a missing node when it is empty or not JSON.
   *
   * @param text the text
   * @return the parsed tree, or a missing node
   */
  public static JsonNode parseLenient(String text) {
    if (text == null || text.isBlank()) {
      return MissingNode.getInstance();
    }
    try {
      return MAPPER.readTree(text);
    } catch (JsonProcessingException e) {
      return MissingNode.getInstance();
    }
  }

  /**
   * A text field, or null when absent, empty or not a string.
   *
   * @param node the object
   * @param field the field name
   * @return the value or null
   */
  public static String str(JsonNode node, String field) {
    JsonNode v = node == null ? null : node.get(field);
    return (v != null && v.isTextual() && !v.textValue().isEmpty()) ? v.textValue() : null;
  }

  /**
   * A text field, or the empty string.
   *
   * @param node the object
   * @param field the field name
   * @return the value or ""
   */
  public static String strOrEmpty(JsonNode node, String field) {
    String s = str(node, field);
    return s == null ? "" : s;
  }

  /**
   * A numeric field as a long, or 0.
   *
   * @param node the object
   * @param field the field name
   * @return the value or 0
   */
  public static long num(JsonNode node, String field) {
    JsonNode v = node == null ? null : node.get(field);
    return (v != null && v.isNumber()) ? v.longValue() : 0L;
  }

  /**
   * A numeric field as an Integer, or null.
   *
   * @param node the object
   * @param field the field name
   * @return the value or null
   */
  public static Integer intOrNull(JsonNode node, String field) {
    JsonNode v = node == null ? null : node.get(field);
    return (v != null && v.isNumber()) ? v.intValue() : null;
  }

  /**
   * True only when the field is the JSON literal {@code true}.
   *
   * @param node the object
   * @param field the field name
   * @return the value
   */
  public static boolean isTrue(JsonNode node, String field) {
    JsonNode v = node == null ? null : node.get(field);
    return v != null && v.isBoolean() && v.booleanValue();
  }

  /**
   * False only when the field is the JSON literal {@code false}.
   *
   * @param node the object
   * @param field the field name
   * @return the value
   */
  public static boolean notFalse(JsonNode node, String field) {
    JsonNode v = node == null ? null : node.get(field);
    return v == null || !v.isBoolean() || v.booleanValue();
  }

  /**
   * The object elements of an array field, mapped.
   *
   * @param node the object
   * @param field the field name
   * @param mapper maps each element
   * @param <T> the element type
   * @return an unmodifiable list, empty when absent
   */
  public static <T> List<T> objects(JsonNode node, String field, Function<JsonNode, T> mapper) {
    JsonNode v = node == null ? null : node.get(field);
    if (v == null || !v.isArray()) {
      return List.of();
    }
    List<T> out = new ArrayList<>();
    for (JsonNode e : v) {
      if (e.isObject()) {
        out.add(mapper.apply(e));
      }
    }
    return Collections.unmodifiableList(out);
  }

  /**
   * The string elements of an array field.
   *
   * @param node the object
   * @param field the field name
   * @return an unmodifiable list, empty when absent
   */
  public static List<String> strings(JsonNode node, String field) {
    JsonNode v = node == null ? null : node.get(field);
    if (v == null || !v.isArray()) {
      return List.of();
    }
    List<String> out = new ArrayList<>();
    for (JsonNode e : v) {
      if (e.isTextual()) {
        out.add(e.textValue());
      }
    }
    return Collections.unmodifiableList(out);
  }

  /**
   * An object field as a map, or null when absent or not an object.
   *
   * @param node the object
   * @param field the field name
   * @return an unmodifiable map or null
   */
  public static Map<String, Object> map(JsonNode node, String field) {
    JsonNode v = node == null ? null : node.get(field);
    if (v == null || !v.isObject()) {
      return null;
    }
    return Collections.unmodifiableMap(MAPPER.convertValue(v, MAP_TYPE));
  }

  /**
   * An object node as a map.
   *
   * @param node an object node
   * @return a mutable map
   */
  public static Map<String, Object> toMap(JsonNode node) {
    return MAPPER.convertValue(node, MAP_TYPE);
  }
}
