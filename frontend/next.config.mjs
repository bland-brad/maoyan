export default {
  async rewrites() {
    return ['/ajax', '/api'].map(prefix => ({
      source: prefix + '/:path*',
      destination: 'http://127.0.0.1:8091' + prefix + '/:path*'
    }))
  }
}
