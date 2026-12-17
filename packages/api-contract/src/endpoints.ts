/**
 * 后端 Web 接口路径（阶段四冻结的 50 条，v1.8.0 商品 SKU 化后路径与参数名同步，根路径绝对形式）。
 *
 * 为什么不带 /api 前缀的「相对形式」：三端（买家/卖家/E2E）都要用同一份路径，
 * 而 E2E 以 origin 为 baseURL、两个 SPA 以 origin 为 baseURL（v1.7.2 起），
 * 根路径绝对形式是唯一不用二次拼接的写法。
 *
 * 带参路径一律 encodeURIComponent，调用方不要再手拼。
 */
export const ENDPOINTS = {
  // 公共
  publicHealth: '/api/public/health',
  publicCategories: '/api/public/categories',
  publicGoods: '/api/public/goods',
  publicGoodsItem: (id: string) => '/api/public/goods/' + encodeURIComponent(id),

  // 买家账号与媒体
  buyerRegister: '/api/buyer/auth/register',
  buyerSession: '/api/buyer/auth/session',
  buyerPhoneCode: '/api/buyer/auth/phone-code',
  buyerPhoneSession: '/api/buyer/auth/session/phone-code',
  buyerPassword: '/api/buyer/auth/password',
  buyerPasswordReset: '/api/buyer/auth/password/reset',
  buyerMedia: '/api/buyer/media',

  // 购物车与收藏（都按 SKU）
  buyerCart: '/api/buyer/cart',
  buyerCartItem: (skuId: string) => '/api/buyer/cart/' + encodeURIComponent(skuId),
  buyerCartMoveToFavorites: '/api/buyer/cart/move-to-favorites',
  buyerFavorites: '/api/buyer/favorites',
  buyerFavorite: (skuId: string) => '/api/buyer/favorites/' + encodeURIComponent(skuId),

  // 订单
  buyerOrders: '/api/buyer/orders',
  buyerOrder: (id: string) => '/api/buyer/orders/' + encodeURIComponent(id),
  buyerOrderItems: (id: string) => '/api/buyer/orders/' + encodeURIComponent(id) + '/items',
  buyerOrderPay: (id: string) => '/api/buyer/orders/' + encodeURIComponent(id) + '/pay',
  buyerOrderConfirmReceipt: (id: string) => '/api/buyer/orders/' + encodeURIComponent(id) + '/confirm-receipt',
  buyerOrderCancel: (id: string) => '/api/buyer/orders/' + encodeURIComponent(id) + '/cancel',
  buyerOrderAddress: (id: string) =>
    '/api/buyer/orders/' + encodeURIComponent(id) + '/address',

  // 地址
  buyerAddresses: '/api/buyer/addresses',
  buyerAddress: (id: string) => '/api/buyer/addresses/' + encodeURIComponent(id),
  buyerAddressDefault: (id: string) => '/api/buyer/addresses/' + encodeURIComponent(id) + '/default',

  // 售后
  buyerAftersales: '/api/buyer/aftersales',
  buyerAftersale: (id: string) => '/api/buyer/aftersales/' + encodeURIComponent(id),

  // 卖家账号与媒体
  sellerSession: '/api/seller/auth/session',
  sellerPassword: '/api/seller/auth/password',
  sellerMedia: '/api/seller/media',

  // 类别
  sellerCategories: '/api/seller/categories',
  sellerCategoryL1: '/api/seller/categories/l1',
  sellerCategoryL1Item: (id: string) => '/api/seller/categories/l1/' + encodeURIComponent(id),
  sellerCategoryL2: '/api/seller/categories/l2',
  sellerCategoryL2Item: (id: string) => '/api/seller/categories/l2/' + encodeURIComponent(id),

  // 商品
  sellerGoods: '/api/seller/goods',
  sellerGoodsItem: (id: string) => '/api/seller/goods/' + encodeURIComponent(id),
  sellerGoodsSkuStock: (id: string, skuId: string) =>
    '/api/seller/goods/' + encodeURIComponent(id) + '/skus/' + encodeURIComponent(skuId) + '/stock',
  sellerGoodsOffShelf: (id: string) => '/api/seller/goods/' + encodeURIComponent(id) + '/off-shelf',
  sellerGoodsCategory: (id: string) => '/api/seller/goods/' + encodeURIComponent(id) + '/category',

  // 客户
  sellerCustomers: '/api/seller/customers',
  sellerCustomer: (id: string) => '/api/seller/customers/' + encodeURIComponent(id),

  // 订单
  sellerOrders: '/api/seller/orders',
  sellerOrder: (id: string) => '/api/seller/orders/' + encodeURIComponent(id),
  sellerOrderItems: (id: string) => '/api/seller/orders/' + encodeURIComponent(id) + '/items',
  sellerOrderConfirm: (id: string) => '/api/seller/orders/' + encodeURIComponent(id) + '/confirm',
  sellerOrderPrepare: (id: string) => '/api/seller/orders/' + encodeURIComponent(id) + '/prepare',
  sellerOrderShip: (id: string) => '/api/seller/orders/' + encodeURIComponent(id) + '/ship',
  sellerOrderLogistics: (id: string) => '/api/seller/orders/' + encodeURIComponent(id) + '/logistics',
  sellerOrderCancel: (id: string) => '/api/seller/orders/' + encodeURIComponent(id) + '/cancel',

  // 售后
  sellerAftersales: '/api/seller/aftersales',
  sellerAftersale: (id: string) => '/api/seller/aftersales/' + encodeURIComponent(id),
  sellerAftersaleComplete: (id: string) => '/api/seller/aftersales/' + encodeURIComponent(id) + '/complete',
  sellerAftersaleCancel: (id: string) => '/api/seller/aftersales/' + encodeURIComponent(id) + '/cancel',
} as const
