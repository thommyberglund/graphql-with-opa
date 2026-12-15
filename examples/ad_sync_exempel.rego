package graphql.authz

import rego.v1

# ---------------------------------------------------------------------------
# AD Sync exempel – extern data som synkas från Active Directory
#
# En extern tjänst (Java/Python) synkar periodiskt:
#   PUT /v1/data/ad_directory
#   {
#     "users": {"alice": ["Neo4j-GraphQL-Readers"], "bob": ["Neo4j-GraphQL-Admins"]},
#     "role_map": {
#       "Neo4j-GraphQL-Readers": ["reader"],
#       "Neo4j-GraphQL-Editors": ["editor"],
#       "Neo4j-GraphQL-Admins":  ["admin"]
#     }
#   }
#
#   PUT /v1/data/permissions
#   {
#     "nodes": {
#       "char-1": {"roles": ["admin", "editor"], "owner": "alice"},
#       "char-2": {"roles": ["admin"], "owner": "bob"}
#     }
#   }
# ---------------------------------------------------------------------------

default allow := false

# Resolve the caller's AD groups from the synced directory snapshot
user_groups := {g | some g in data.ad_directory.users[input.user]}

# Map AD groups to application roles
effective_roles := {r |
    some group in user_groups
    some r in data.ad_directory.role_map[group]
}

# Helper predicates
is_admin if "admin" in effective_roles
is_editor if "editor" in effective_roles
is_reader if "reader" in effective_roles

restricted_fields := {"secretPlots", "gmNotes"}

# 1. Admins have unrestricted access
allow if {
    is_admin
}

# 2. Editors can do queries and mutations on non-restricted fields
allow if {
    not is_admin
    is_editor
    not input.field in restricted_fields
}

# 3. Readers can only query non-restricted fields
allow if {
    not is_admin
    not is_editor
    is_reader
    input.operation == "Query"
    not input.field in restricted_fields
}

# Visibility statuses per role for Cypher filtering
allowed_statuses := ["PUBLISHED", "DRAFT", "SECRET"] if {
    is_admin
} else := ["PUBLISHED", "DRAFT"] if {
    is_editor
} else := ["PUBLISHED"] if {
    is_reader
} else := []

# Node-level decision using external permission data
node_allowed(node_id) if {
    is_admin
}

node_allowed(node_id) if {
    not is_admin
    perm := data.permissions.nodes[node_id]
    some r in effective_roles
    r in perm.roles
}
