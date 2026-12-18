# EAuctions 1.0.0

Paper 26.3 / Java 25 / Maven / Vault

## Build
Run:
    mvn clean package

Output:
    target/EAuctions-1.0.0.jar

## Install
1. Install Vault and an economy provider (for example EssentialsX).
2. Copy EAuctions-1.0.0.jar into the server's plugins folder.
3. Restart the server.

## Commands
- /ah
- /ah sell <price>  (supports 2k, 1.5m, 3b, 1t)
- /ah search
- /ah toggle
- /ah reload

## Permissions
- eauctions.use
- eauctions.sell
- eauctions.toggle
- eauctions.reload

Favorites are saved by auction ID in favorites.yml.
Listings and their original IDs are saved in auctions.yml.
