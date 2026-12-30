// urlencode asks iconv-lite for other charsets. Android knows them already, so its big tables stay out.
import { encodeText, decodeBytes } from './prelude.js';
export default { encode: (text, charset) => encodeText(text, charset), decode: (bytes, charset) => decodeBytes(bytes, charset) };
