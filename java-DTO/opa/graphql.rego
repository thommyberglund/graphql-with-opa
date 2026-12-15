package graphql.authz

import rego.v1

# ---------------------------------------------------------------------------
# Extern data (synkas från AD / permission store, ingen property på noderna):
#
#   data.ad_directory.users["alice"] = ["Neo4j-GraphQL-Readers"]
#   data.ad_directory.role_map["Neo4j-GraphQL-Readers"] = ["reader"]
#   data.ad_directory.role_map["Neo4j-GraphQL-Editors"] = ["editor"]
#   data.ad_directory.role_map["Neo4j-GraphQL-Admins"]  = ["admin"]
#
#   data.permissions.nodes["char-1"] = {"roles": ["admin", "editor"], "owner": "alice"}
#   data.permissions.nodes["char-2"] = {"roles": ["admin"], "owner": "bob"}
# ---------------------------------------------------------------------------

default decision := {
    "allow": false,
    "allowAllStatuses": false,
    "deniedStatuses": ["draft", "private", "restricted"],
    "requireOwnerMatch": false,
}

# --- Rollbaserat beslut på fält/typ-nivå (ingen nodeId) ----------------------

decision := {
    "allow": true,
    "allowAllStatuses": true,
    "deniedStatuses": [],
    "requireOwnerMatch": false,
} if {
    "admin" in effective_roles
}

decision := {
    "allow": true,
    "allowAllStatuses": false,
    "deniedStatuses": ["private", "restricted"],
    "requireOwnerMatch": false,
} if {
    not "admin" in effective_roles
    "editor" in effective_roles
}

decision := {
    "allow": input.operation == "query",
    "allowAllStatuses": false,
    "deniedStatuses": ["draft", "private", "restricted"],
    "requireOwnerMatch": false,
} if {
    not "admin" in effective_roles
    not "editor" in effective_roles
    "reader" in effective_roles
}

# --- Batch-beslut per nod (nodeIds skickas från Java) ----------------------

default batch_decision := {}

batch_decision[node_id] := node_decision(node_id) if {
    some node_id in input.nodeIds
}

node_decision(node_id) := {
    "allow": allowed,
    "allowAllStatuses": "admin" in effective_roles,
    "deniedStatuses": denied_statuses_for(effective_roles),
    "requireOwnerMatch": owner_required,
} if {
    perm := data.permissions.nodes[node_id]
    allowed := role_allows(perm.roles)
    owner_required := perm.owner != null and perm.owner != input.user
}

# --- Hjälpfunktioner ---------------------------------------------------------

effective_roles := input.roles if {
    count(input.roles) > 0
} else := ad_roles

ad_roles := {r |
    some group in data.ad_directory.users[input.user]
    some r in data.ad_directory.role_map[group]
}

role_allows(allowed_roles) if {
    "admin" in effective_roles
}

role_allows(allowed_roles) if {
    some r in effective_roles
    r in allowed_roles
}

denied_statuses_for(roles) := [] if {
    "admin" in roles
}

denied_statuses_for(roles) := ["private", "restricted"] if {
    not "admin" in roles
    "editor" in roles
}

denied_statuses_for(roles) := ["draft", "private", "restricted"]
