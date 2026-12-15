package pl.feedback;

import tools.jackson.databind.JsonNode;

record Campaign(String product, String systemMessage, String initialPrompt) {
    String opening(int rating) {
        String instruction = initialPrompt.replace("{{systemName}}",product);
        return instruction.contains("{{rating}}")
            ? instruction.replace("{{rating}}",Integer.toString(rating))
            : instruction + "\n\nOcena pracownika: " + rating + "/5.";
    }

    static String required(JsonNode fields, String name) {
        var value = fields.path(name);
        String text = value.isString() ? value.asString() :
            "doc".equals(value.path("type").asString("")) ? plainText(value).stripTrailing() : "";
        if (text.isBlank()) throw new IllegalArgumentException("Invalid Jira field: " + name);
        return text;
    }

    // Jira rich text: keep paragraph breaks, ignore formatting and link targets.
    private static String plainText(JsonNode node) {
        String type = node.path("type").asString("");
        if ("text".equals(type)) return node.path("text").asString("");
        if ("hardBreak".equals(type)) return "\n";
        var text = new StringBuilder();
        for (var part : node.path("content")) text.append(plainText(part));
        if ("paragraph".equals(type) || "heading".equals(type) || "codeBlock".equals(type))
            text.append('\n');
        return text.toString();
    }
}
