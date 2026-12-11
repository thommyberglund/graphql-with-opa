package graphql.authz

import rego.v1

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
