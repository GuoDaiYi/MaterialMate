package com.materialmate.app.data.ai

/**
 * Declares all 16 AI tools (7 read-only analytics tools + 9 human-confirmed
 * warehouse mutation tools) with OpenAI-compatible JSON Schemas.
 */
object AiToolRegistry {

    const val TOOL_GET_INVENTORY_OVERVIEW = "get_inventory_overview"
    const val TOOL_SEARCH_INVENTORY_ROLLS = "search_inventory_rolls"
    const val TOOL_GET_CONSUMPTION_SUMMARY = "get_consumption_summary"
    const val TOOL_GET_RECENT_CONSUMPTIONS = "get_recent_consumptions"
    const val TOOL_GET_PRICE_HISTORY = "get_price_history"
    const val TOOL_LIST_SPOOLS = "list_spools"
    const val TOOL_LIST_DICTIONARIES = "list_dictionaries"

    const val TOOL_ADD_CONSUMPTION = "add_consumption"
    const val TOOL_DELETE_CONSUMPTION = "delete_consumption"
    const val TOOL_INBOUND_MATERIALS = "inbound_materials"
    const val TOOL_UPDATE_MATERIAL_STATUS = "update_material_status"
    const val TOOL_ADJUST_MATERIAL_REMAINING = "adjust_material_remaining"
    const val TOOL_DELETE_MATERIAL_ROLL = "delete_material_roll"
    const val TOOL_ADD_SPOOLS = "add_spools"
    const val TOOL_DELETE_SPOOL = "delete_spool"
    const val TOOL_MANAGE_DICTIONARY = "manage_dictionary"

    val allTools: List<AiToolDefinition> = listOf(
        // ── Read-Only Tools (7) ──
        AiToolDefinition(
            name = TOOL_GET_INVENTORY_OVERVIEW,
            description = "Get global active inventory totals (rolls, remaining grams/kg, estimated valuation, spec count), spool status totals, and per-color stock breakdown.",
            parametersSchema = schema(emptyMap()),
            isMutation = false
        ),
        AiToolDefinition(
            name = TOOL_SEARCH_INVENTORY_ROLLS,
            description = "Search filament rolls in inventory by optional status and keyword (brand, material type, subtype, color, ticket_no, note, or spool number). Returns ticket_no, status, remaining_grams, unit_weight_grams, unit_price_yuan, bound_spool_number, and note.",
            parametersSchema = schema(
                properties = mapOf(
                    "status" to mapOf(
                        "type" to "string",
                        "enum" to listOf("UNOPENED", "IN_USE", "USED_UP", "DISCARDED", "LOOSE", "ALL"),
                        "description" to "Optional roll status filter. Omit or use ALL for all statuses."
                    ),
                    "query" to mapOf(
                        "type" to "string",
                        "description" to "Optional literal keyword matching brand, type, subtype, color, ticket_no, note, or spool number."
                    ),
                    "limit" to mapOf(
                        "type" to "integer",
                        "description" to "Maximum rolls to return (default 25, max 50)."
                    )
                )
            ),
            isMutation = false
        ),
        AiToolDefinition(
            name = TOOL_GET_CONSUMPTION_SUMMARY,
            description = "Get today's usage, range consumption total (grams and cost), daily average, comparison vs previous period, per-color and per-spec usage breakdown in the range, and estimated days-of-supply runway per color for restocking advice.",
            parametersSchema = schema(
                properties = mapOf(
                    "range" to mapOf(
                        "type" to "string",
                        "enum" to listOf("7d", "30d", "3m", "6m", "1y"),
                        "description" to "Time window (default 30d)."
                    )
                )
            ),
            isMutation = false
        ),
        AiToolDefinition(
            name = TOOL_GET_RECENT_CONSUMPTIONS,
            description = "Get recent real CONSUME log entries including log_id (needed for delete_consumption), ticket_no, material spec, grams, cost, remaining_after, and occurred_at.",
            parametersSchema = schema(
                properties = mapOf(
                    "limit" to mapOf(
                        "type" to "integer",
                        "description" to "Maximum log rows to return (default 20, max 50)."
                    )
                )
            ),
            isMutation = false
        ),
        AiToolDefinition(
            name = TOOL_GET_PRICE_HISTORY,
            description = "Get purchase price history per material spec (latest yuan/kg, average yuan/kg, change vs first purchase, and recent orders).",
            parametersSchema = schema(
                properties = mapOf(
                    "query" to mapOf(
                        "type" to "string",
                        "description" to "Optional keyword to filter spec names."
                    ),
                    "limit" to mapOf(
                        "type" to "integer",
                        "description" to "Maximum specs to return (default 15, max 30)."
                    )
                )
            ),
            isMutation = false
        ),
        AiToolDefinition(
            name = TOOL_LIST_SPOOLS,
            description = "List physical spools filtered by status (AVAILABLE, BOUND, EXHAUSTED, ALL), optional type_name, and optional keyword.",
            parametersSchema = schema(
                properties = mapOf(
                    "status" to mapOf(
                        "type" to "string",
                        "enum" to listOf("AVAILABLE", "BOUND", "EXHAUSTED", "ALL"),
                        "description" to "Spool status filter (default ALL)."
                    ),
                    "type_name" to mapOf(
                        "type" to "string",
                        "description" to "Optional exact spool type name."
                    ),
                    "query" to mapOf(
                        "type" to "string",
                        "description" to "Optional search keyword."
                    ),
                    "limit" to mapOf(
                        "type" to "integer",
                        "description" to "Maximum spools to return (default 30, max 50)."
                    )
                )
            ),
            isMutation = false
        ),
        AiToolDefinition(
            name = TOOL_LIST_DICTIONARIES,
            description = "List all configured brands (with codes), material types, subtypes, colors (with hex and codes), spool types, and weight presets.",
            parametersSchema = schema(emptyMap()),
            isMutation = false
        ),

        // ── Write Tools (9) — STRICTLY Require Human Confirmation ──
        AiToolDefinition(
            name = TOOL_ADD_CONSUMPTION,
            description = "Request user confirmation to log filament consumption on a roll identified by ticket_no. If the roll is UNOPENED and has no bound spool, pass spool_number or new_spool_type_name.",
            parametersSchema = schema(
                properties = mapOf(
                    "ticket_no" to mapOf("type" to "string", "description" to "Exact roll ticket number (e.g. 261208-BAM-BK-PLA-Basic-01)."),
                    "grams" to mapOf("type" to "integer", "description" to "Grams consumed (must be > 0 and <= current remaining grams)."),
                    "spool_number" to mapOf("type" to "string", "description" to "Optional idle spool number to bind if the roll is UNOPENED and unbound."),
                    "new_spool_type_name" to mapOf("type" to "string", "description" to "Optional spool type name to register a new spool and bind if the roll is UNOPENED and unbound.")
                ),
                required = listOf("ticket_no", "grams")
            ),
            isMutation = true
        ),
        AiToolDefinition(
            name = TOOL_DELETE_CONSUMPTION,
            description = "Request user confirmation to delete a CONSUME log entry by log_id (restores grams to the roll if it is still active).",
            parametersSchema = schema(
                properties = mapOf(
                    "log_id" to mapOf("type" to "integer", "description" to "Exact log_id from get_recent_consumptions.")
                ),
                required = listOf("log_id")
            ),
            isMutation = true,
            isDestructive = true
        ),
        AiToolDefinition(
            name = TOOL_INBOUND_MATERIALS,
            description = "Request user confirmation to add 1-99 new rolls into inventory (batch inbound).",
            parametersSchema = schema(
                properties = mapOf(
                    "brand_name" to mapOf("type" to "string", "description" to "Brand name (prefer existing dictionary name)."),
                    "type_name" to mapOf("type" to "string", "description" to "Material type name (e.g. PLA, PETG)."),
                    "subtype_name" to mapOf("type" to "string", "description" to "Optional subtype name (defaults to Basic or first subtype)."),
                    "color_names" to mapOf(
                        "type" to "array",
                        "items" to mapOf("type" to "string"),
                        "description" to "List of 1-3 color names from dictionary (e.g. [\"黑色\"])."
                    ),
                    "unit_weight_grams" to mapOf("type" to "integer", "description" to "Single roll weight in grams (default 1000, range 50..20000)."),
                    "roll_count" to mapOf("type" to "integer", "description" to "Number of rolls to inbound (default 1, range 1..99)."),
                    "total_price_yuan" to mapOf("type" to "number", "description" to "Optional total price in RMB yuan for the whole batch."),
                    "unit_price_yuan" to mapOf("type" to "number", "description" to "Optional unit price in RMB yuan per roll."),
                    "inbound_date" to mapOf("type" to "string", "description" to "Optional inbound date yyyy-MM-dd (default today)."),
                    "note" to mapOf("type" to "string", "description" to "Optional note (max 100 chars)."),
                    "spool_mode" to mapOf(
                        "type" to "string",
                        "enum" to listOf("NONE", "NEW_OEM", "EXISTING"),
                        "description" to "Optional spool assignment mode: NONE (default), NEW_OEM (register new matching OEM spool per roll), EXISTING (use existing_spool_numbers)."
                    ),
                    "existing_spool_numbers" to mapOf(
                        "type" to "array",
                        "items" to mapOf("type" to "string"),
                        "description" to "Required when spool_mode is EXISTING; one idle spool number per roll."
                    )
                ),
                required = listOf("brand_name", "type_name", "color_names")
            ),
            isMutation = true
        ),
        AiToolDefinition(
            name = TOOL_UPDATE_MATERIAL_STATUS,
            description = "Request user confirmation to change a roll's status (UNOPENED, IN_USE, USED_UP, DISCARDED, LOOSE). DISCARDED and LOOSE (when IN_USE) require a non-empty reason.",
            parametersSchema = schema(
                properties = mapOf(
                    "ticket_no" to mapOf("type" to "string", "description" to "Exact roll ticket number."),
                    "status" to mapOf(
                        "type" to "string",
                        "enum" to listOf("UNOPENED", "IN_USE", "USED_UP", "DISCARDED", "LOOSE"),
                        "description" to "Target material status."
                    ),
                    "reason" to mapOf("type" to "string", "description" to "Reason text (required for DISCARDED or releasing an IN_USE roll to LOOSE)."),
                    "spool_number" to mapOf("type" to "string", "description" to "Optional idle spool number when transitioning an unbound roll to IN_USE."),
                    "new_spool_type_name" to mapOf("type" to "string", "description" to "Optional spool type name to create and bind when transitioning an unbound roll to IN_USE.")
                ),
                required = listOf("ticket_no", "status")
            ),
            isMutation = true
        ),
        AiToolDefinition(
            name = TOOL_ADJUST_MATERIAL_REMAINING,
            description = "Request user confirmation to manually adjust a roll's remaining grams (for calibration or scale correction) and optional note.",
            parametersSchema = schema(
                properties = mapOf(
                    "ticket_no" to mapOf("type" to "string", "description" to "Exact roll ticket number."),
                    "remaining_grams" to mapOf("type" to "integer", "description" to "New remaining grams (0..unit_weight_grams)."),
                    "note" to mapOf("type" to "string", "description" to "Optional updated note.")
                ),
                required = listOf("ticket_no", "remaining_grams")
            ),
            isMutation = true
        ),
        AiToolDefinition(
            name = TOOL_DELETE_MATERIAL_ROLL,
            description = "Request user confirmation to permanently delete a filament roll identified by ticket_no.",
            parametersSchema = schema(
                properties = mapOf(
                    "ticket_no" to mapOf("type" to "string", "description" to "Exact roll ticket number."),
                    "delete_bound_spool" to mapOf("type" to "boolean", "description" to "If bound to a spool, true deletes the spool too; false (default) keeps/releases the spool.")
                ),
                required = listOf("ticket_no")
            ),
            isMutation = true,
            isDestructive = true
        ),
        AiToolDefinition(
            name = TOOL_ADD_SPOOLS,
            description = "Request user confirmation to register 1-20 empty physical spools of an existing spool type.",
            parametersSchema = schema(
                properties = mapOf(
                    "spool_type_name" to mapOf("type" to "string", "description" to "Exact spool type name from list_dictionaries."),
                    "count" to mapOf("type" to "integer", "description" to "Number of spools to register (default 1, range 1..20)."),
                    "detachable" to mapOf("type" to "boolean", "description" to "Optional override for detachable flag (defaults to type default).")
                ),
                required = listOf("spool_type_name")
            ),
            isMutation = true
        ),
        AiToolDefinition(
            name = TOOL_DELETE_SPOOL,
            description = "Request user confirmation to permanently delete a physical spool by spool_number.",
            parametersSchema = schema(
                properties = mapOf(
                    "spool_number" to mapOf("type" to "string", "description" to "Exact spool number (e.g. BAM-001)."),
                    "delete_bound_material" to mapOf("type" to "boolean", "description" to "If bound to a roll, true deletes the roll too; false (default) keeps the roll.")
                ),
                required = listOf("spool_number")
            ),
            isMutation = true,
            isDestructive = true
        ),
        AiToolDefinition(
            name = TOOL_MANAGE_DICTIONARY,
            description = "Request user confirmation to add or delete dictionary items (brands, material types, subtypes, colors, or unused spool types).",
            parametersSchema = schema(
                properties = mapOf(
                    "action" to mapOf(
                        "type" to "string",
                        "enum" to listOf("add_brand", "delete_brand", "add_type", "add_subtype", "add_color", "delete_spool_type"),
                        "description" to "Dictionary operation."
                    ),
                    "name" to mapOf("type" to "string", "description" to "Item name."),
                    "code" to mapOf("type" to "string", "description" to "1-3 letter code (required for add_brand and add_color)."),
                    "hex" to mapOf("type" to "string", "description" to "HEX color like #FF5722 (required for add_color)."),
                    "create_original_spool" to mapOf("type" to "boolean", "description" to "For add_brand: also create the matching OEM spool type (default true).")
                ),
                required = listOf("action", "name")
            ),
            isMutation = true
        )
    )

    private val byName: Map<String, AiToolDefinition> = allTools.associateBy { it.name }

    fun find(name: String): AiToolDefinition? = byName[name]

    fun isMutation(name: String): Boolean = byName[name]?.isMutation ?: false

    private fun schema(
        properties: Map<String, Any?>,
        required: List<String> = emptyList()
    ): Map<String, Any?> {
        val map = LinkedHashMap<String, Any?>()
        map["type"] = "object"
        map["properties"] = properties
        if (required.isNotEmpty()) {
            map["required"] = required
        }
        return map
    }
}
