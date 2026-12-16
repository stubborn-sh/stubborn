import type { Attr, Document, Element, Node } from "@xmldom/xmldom";
import xpath from "xpath";
import { isBlank } from "./java-values.js";
import { parseXmlDocument } from "./xml-matcher.js";

/**
 * A port of the JVM's `XmlToXPathsConverter`: an XML request body becomes one `matchesXPath`
 * equality per text node and attribute, with the JVM's XPath shapes (`/a/b[2]/text()`,
 * `/a/@id`, `*[local-name()='a' and namespace-uri()='urn']` under a default namespace).
 */

const ELEMENT_NODE = 1;
const ATTRIBUTE_NODE = 2;
const TEXT_NODE = 3;
const CDATA_SECTION_NODE = 4;
const PROCESSING_INSTRUCTION_NODE = 7;
const COMMENT_NODE = 8;
const DOCUMENT_NODE = 9;
const DOCUMENT_TYPE_NODE = 10;
const NOTATION_NODE = 12;

/** An XPath with the value its node holds. */
export interface XPathEquality {
  readonly xPath: string;
  readonly value: string;
}

export class XmlConversionError extends Error {}

export function parseContractXml(text: string): Document {
  const doc = parseXmlDocument(text);
  if (doc === null) throw new XmlConversionError(`Not well-formed XML: ${text}`);
  return doc;
}

function isValueNode(node: Node): boolean {
  const t = node.nodeType;
  return (
    t === TEXT_NODE ||
    t === CDATA_SECTION_NODE ||
    t === COMMENT_NODE ||
    t === DOCUMENT_TYPE_NODE ||
    t === PROCESSING_INSTRUCTION_NODE ||
    t === NOTATION_NODE
  );
}

function childNodes(node: Node): Node[] {
  const out: Node[] = [];
  for (let child = node.firstChild; child !== null; child = child.nextSibling) out.push(child);
  return out;
}

/** Attributes in Xerces' order: sorted by name. */
function attributes(node: Node): Attr[] {
  if (node.nodeType !== ELEMENT_NODE) return [];
  const map = (node as Element).attributes;
  const out: Attr[] = [];
  for (let i = 0; i < map.length; i++) {
    const attr = map.item(i);
    if (attr !== null) out.push(attr);
  }
  return out.sort((a, b) => (a.nodeName < b.nodeName ? -1 : a.nodeName > b.nodeName ? 1 : 0));
}

function withParents(node: Node): Node[] {
  const list: Node[] = [node];
  let current: Node | null =
    node.nodeType === ATTRIBUTE_NODE ? (node as Attr).ownerElement : node.parentNode;
  while (current !== null && current.nodeType !== DOCUMENT_NODE) {
    list.push(current);
    current = current.parentNode;
  }
  return list;
}

/** `XmlToXPathsConverter.mapToMatchers`. */
export function xmlEqualities(doc: Document): XPathEquality[] {
  const valueNodes: Node[][] = [];
  const attrs: Attr[] = [];
  const addValueNodes = (node: Node): void => {
    for (const child of childNodes(node)) {
      attrs.push(...attributes(child));
      if (isValueNode(child) && !isBlank(child.nodeValue)) valueNodes.push(withParents(child));
      else addValueNodes(child);
    }
  };
  addValueNodes(doc);
  for (const attr of attrs) valueNodes.push(withParents(attr));

  const result: XPathEquality[] = [];
  for (const nodes of valueNodes) {
    const first = nodes[0] as Node;
    if (first.nodeType === ATTRIBUTE_NODE && first.nodeName === "xmlns") continue;
    result.push({
      xPath: buildXPath([...nodes].reverse()),
      value: first.nodeValue ?? "",
    });
  }
  return result;
}

function defaultNamespaceOn(node: Node): string | null {
  if (node.nodeType !== ELEMENT_NODE) return null;
  const attr = (node as Element).getAttributeNode("xmlns");
  return attr === null ? null : attr.value;
}

/** 1-based position of an element among the siblings with its name. */
function positionAmongSameNamedSiblings(node: Node): number {
  let position = 1;
  for (let p = node.previousSibling; p !== null; p = p.previousSibling) {
    if (p.nodeType === ELEMENT_NODE && p.nodeName === node.nodeName) position++;
  }
  return position;
}

function elementStep(node: Node): string {
  const name = node.nodeName;
  if (name.includes(":")) return name;
  const own = defaultNamespaceOn(node);
  if (own !== null) {
    return `*[local-name()='${name}'${own.trim() !== "" ? ` and namespace-uri()='${own}'` : ""}]`;
  }
  for (let p = node.parentNode; p !== null; p = p.parentNode) {
    if (defaultNamespaceOn(p) !== null) return `*[local-name()='${name}']`;
  }
  return name;
}

/**
 * `XmlToXPathsConverter.buildXPath`: the XPath of a value node, given the nodes from the document
 * element down to it. Every element that is not the first of its name among its siblings gets its
 * position, so a repeated parent is told apart on the element that repeats (`/a/b[2]/c/text()`).
 */
function buildXPath(nodes: readonly Node[]): string {
  const steps = nodes.slice(0, -1).map((node) => {
    const position = positionAmongSameNamedSiblings(node);
    return position === 1 ? elementStep(node) : `${elementStep(node)}[${position}]`;
  });
  const closing = nodes[nodes.length - 1] as Node;
  if (closing.nodeType === ATTRIBUTE_NODE) {
    const name = closing.nodeName;
    steps.push(name.startsWith("xmlns:") ? `namespace::${name.slice(6)}` : `@${name}`);
  } else steps.push("text()");
  return `/${steps.join("/")}`;
}

/** `DOMNamespaceContext`: every `xmlns:` prefix, the deepest declaration first. */
function namespaces(doc: Document): Record<string, string> {
  const map: Record<string, string> = {};
  const visit = (node: Node): void => {
    for (const child of childNodes(node)) if (child.nodeType === ELEMENT_NODE) visit(child);
    for (const attr of attributes(node)) {
      const local = attr.localName;
      if (attr.prefix === "xmlns" && local !== null && !(local in map)) map[local] = attr.value;
    }
  };
  if (doc.documentElement !== null) visit(doc.documentElement);
  return map;
}

/** Prefix for a default namespace, which XPath 1.0 cannot refer to without one. */
const DEFAULT_NAMESPACE_PREFIX = "defaultNs";

/**
 * `XmlToXPathsConverter.namespaces`: the `xPathNamespaces` of a stub for this body, `null` when it
 * uses none. WireMock only parses a request with namespace support when the stub lists at least
 * one, so a body with nothing but default namespaces gets one of those under a made-up prefix.
 */
export function xPathNamespaces(doc: Document): Record<string, string> | null {
  const declared = Object.entries(namespaces(doc));
  if (declared.length > 0) {
    return Object.fromEntries(declared.sort(([a], [b]) => (a < b ? -1 : a > b ? 1 : 0)));
  }
  const elements = doc.getElementsByTagName("*");
  for (let i = 0; i < elements.length; i++) {
    const element = elements.item(i);
    const uri = element === null ? null : defaultNamespaceOn(element);
    if (uri !== null && !isBlank(uri)) return { [DEFAULT_NAMESPACE_PREFIX]: uri };
  }
  return null;
}

/** `XmlToXPathsConverter.removeMatchingXPaths`: drops the text the body matchers cover. */
export function removeMatchingXPaths(doc: Document, paths: readonly string[]): void {
  const root = doc.documentElement;
  if (root === null) return;
  const ns = namespaces(doc);
  for (const path of paths) {
    let nodes: unknown;
    try {
      nodes = xpath.useNamespaces(ns)(path, root as unknown as globalThis.Node);
    } catch (err: unknown) {
      throw new XmlConversionError(`Invalid XPath [${path}]: ${String(err)}`);
    }
    if (!Array.isArray(nodes)) continue;
    for (const node of nodes as Node[]) removeNode(node);
  }
  normalize(doc);
}

function removeNode(node: Node | null): void {
  if (node === null) return;
  if (isValueNode(node)) node.parentNode?.removeChild(node);
  else removeNode(node.nodeType === ATTRIBUTE_NODE ? null : node.parentNode);
}

/** `Document.normalizeDocument()`: merges adjacent text nodes and drops empty ones. */
function normalize(node: Node): void {
  for (let child = node.firstChild; child !== null;) {
    const next: Node | null = child.nextSibling;
    if (child.nodeType === TEXT_NODE) {
      if (next !== null && next.nodeType === TEXT_NODE) {
        (child as unknown as { appendData(d: string): void }).appendData(next.nodeValue ?? "");
        node.removeChild(next);
        continue;
      }
      if ((child.nodeValue ?? "") === "") {
        node.removeChild(child);
        child = next;
        continue;
      }
    } else normalize(child);
    child = next;
  }
}

/** `XPath.evaluate(path, documentElement)` as a string (`retrieveValueFromBody`). */
export function xPathString(doc: Document, path: string): string {
  const root = doc.documentElement;
  if (root === null) return "";
  try {
    // `string(...)` evaluates to a string.
    const value: unknown = xpath.useNamespaces(namespaces(doc))(
      `string(${path})`,
      root as unknown as globalThis.Node,
      true,
    );
    if (typeof value === "number" || typeof value === "boolean") return String(value);
    return typeof value === "string" ? value : "";
  } catch (err: unknown) {
    throw new XmlConversionError(`Invalid XPath [${path}]: ${String(err)}`);
  }
}
