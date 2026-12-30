// The little that urlencode's decode() and cheerio's load() use of Node's Buffer.
export const Buffer = { from: list => Uint8Array.from(list), isBuffer: () => false };
