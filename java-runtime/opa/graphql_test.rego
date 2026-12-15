package graphql.authz

import rego.v1

# --- Testdata för extern data (AD + permissions) -----------------------------

test_ad_data := {
    "ad_directory": {
        "users": {
            "alice": ["Neo4j-GraphQL-Readers"],
            "bob": ["Neo4j-GraphQL-Admins"],
            "carol": ["Neo4j-GraphQL-Editors"],
        },
        "role_map": {
            "Neo4j-GraphQL-Readers": ["reader"],
            "Neo4j-GraphQL-Editors": ["editor"],
            "Neo4j-GraphQL-Admins": ["admin"],
        },
    },
    "permissions": {
        "nodes": {
            "char-1": {"roles": ["admin", "editor"], "owner": "alice"},
            "char-2": {"roles": ["admin"], "owner": "bob"},
            "scene-1": {"roles": ["admin", "editor", "reader"], "owner": null},
        },
    },
}

# --- Rollbaserade beslut (fält/typ-nivå) ------------------------------------

test_admin_allowed_all if {
    res := decision with input as {
        "user": "bob",
        "roles": ["admin"],
        "operation": "mutation",
        "field": "createCharacter",
        "targetType": "Character",
    }
    res.allow == true
    res.allowAllStatuses == true
    res.deniedStatuses == []
}

test_editor_allowed_mutation_and_query if {
    res := decision with input as {
        "user": "carol",
        "roles": ["editor"],
        "operation": "mutation",
        "field": "updateCharacter",
        "targetType": "Character",
    }
    res.allow == true
    res.allowAllStatuses == false
    res.deniedStatuses == ["private", "restricted"]
}

test_reader_allowed_query if {
    res := decision with input as {
        "user": "alice",
        "roles": ["reader"],
        "operation": "query",
        "field": "characters",
        "targetType": "Character",
    }
    res.allow == true
    res.deniedStatuses == ["draft", "private", "restricted"]
}

test_reader_denied_mutation if {
    res := decision with input as {
        "user": "alice",
        "roles": ["reader"],
        "operation": "mutation",
        "field": "createCharacter",
        "targetType": "Character",
    }
    res.allow == false
}

test_unknown_role_denied if {
    res := decision with input as {
        "user": "eve",
        "roles": ["guest"],
        "operation": "query",
        "field": "characters",
        "targetType": "Character",
    }
    res.allow == false
}

# --- AD-grupper löses till roller via extern data ----------------------------

test_ad_groups_resolved_to_roles if {
    res := decision with input as {
        "user": "alice",
        "roles": [],
        "operation": "query",
        "field": "characters",
        "targetType": "Character",
    } with data.ad_directory as test_ad_data.ad_directory
    res.allow == true
    res.deniedStatuses == ["draft", "private", "restricted"]
}

test_ad_admin_via_group if {
    res := decision with input as {
        "user": "bob",
        "roles": [],
        "operation": "mutation",
        "field": "createCharacter",
        "targetType": "Character",
    } with data.ad_directory as test_ad_data.ad_directory
    res.allow == true
    res.allowAllStatuses == true
}

# --- Node-nivå beslut via extern permission data -----------------------------

test_node_allowed_for_editor if {
    res := batch_decision with input as {
        "user": "carol",
        "roles": ["editor"],
        "nodeIds": ["char-1"],
    } with data.permissions as test_ad_data.permissions
    res["char-1"].allow == true
}

test_node_denied_for_reader_on_admin_only_node if {
    res := batch_decision with input as {
        "user": "alice",
        "roles": ["reader"],
        "nodeIds": ["char-2"],
    } with data.permissions as test_ad_data.permissions
    res["char-2"].allow == false
}

test_batch_decision_multiple_nodes if {
    res := batch_decision with input as {
        "user": "alice",
        "roles": ["reader"],
        "nodeIds": ["char-1", "char-2", "scene-1"],
    } with data.permissions as test_ad_data.permissions
    res["char-1"].allow == false
    res["char-2"].allow == false
    res["scene-1"].allow == true
}

test_node_owner_match_required if {
    res := batch_decision with input as {
        "user": "bob",
        "roles": ["editor"],
        "nodeIds": ["char-1"],
    } with data.permissions as test_ad_data.permissions
    res["char-1"].requireOwnerMatch == true
}
